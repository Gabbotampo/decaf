//! Annotation members as the JVM's annotation proxy answers them.
//!
//! Annotation-driven settings (Carpet's `@Rule`, config libraries'
//! `@Property`) read members the use site never wrote, so the answer is the
//! member's `default` in the annotation interface's `AnnotationDefault`
//! attribute. Members also come in shapes the class-file model stores as
//! strings (enum constants, class literals) or arrays; the member's declared
//! return type says which, so the value is converted against it here:
//!
//! - `String`, primitives: the stored value;
//! - `Class`: the class marker (`Lfoo/Bar;` → `foo/Bar`);
//! - an enum type: the jar enum's constant object, or the `enum/<class>/<NAME>`
//!   marker for an enum outside the jar;
//! - an array of any of these: a runtime-owned array;
//! - a nested annotation: an annotation proxy marker.
//!
//! Java parses every annotation of a class, field or method on the first
//! reflective read of any of them (for a class, its superclasses' too), and
//! parsing an enum constant initializes its enum: the values the use site
//! wrote, and every default of the annotation interface, also an overridden
//! one. [`Runtime::initialize_reflected_annotations`] does the same before the
//! query answers. The order between two defaults of one interface follows
//! `HotSpot`'s method table, which no class file fixes (JDK 25 shows declaration
//! order, its reverse and other orders, depending on the member names, and with
//! `-Xshare:off` it changes between runs). The runtime runs them in declaration
//! order, and counts the read when two of them would initialize different enums
//! whose initialization can be seen ([`Runtime::enum_initialization_is_observable`]).
//!
//! The defaults of an annotation interface nobody holds, and the annotations of a
//! superclass nobody holds, may name enums too: the first read counts them, under the
//! names `<defaults>` and `<annotations>`, and taints what they can reach.

use super::*;

impl ClassFile {
    /// The `AnnotationDefault` value of one annotation member.
    pub(super) fn annotation_default(&self, member: &str) -> Option<AnnotationValue> {
        self.annotation_defaults()?
            .into_iter()
            .find_map(|(name, _, value)| (name == member).then_some(value))
    }

    /// `(member, descriptor, default)` of each annotation member that has an
    /// `AnnotationDefault`, in declaration order, read from the class bytes on
    /// demand like [`ClassFile::field_annotations`].
    fn annotation_defaults(&self) -> Option<Vec<(String, String, AnnotationValue)>> {
        let mut r = self.reader_after_pool()?;
        let pool = &self.pool;
        r.skip(6).ok()?; // access, this, super
        let interfaces = r.u2().ok()? as usize;
        r.skip(interfaces.checked_mul(2)?).ok()?;
        let fields = r.u2().ok()? as usize;
        for _ in 0..fields {
            r.skip(6).ok()?;
            skip_attributes(&mut r, pool).ok()?;
        }
        let methods = r.u2().ok()? as usize;
        let mut defaults = Vec::new();
        for _ in 0..methods {
            let _access = r.u2().ok()?;
            let name = utf8(pool, r.u2().ok()?).ok()?;
            let descriptor = utf8(pool, r.u2().ok()?).ok()?;
            let attributes = r.u2().ok()? as usize;
            for _ in 0..attributes {
                let attribute = utf8(pool, r.u2().ok()?).ok()?;
                let length = r.u4().ok()? as usize;
                let bytes = r.bytes(length).ok()?;
                if attribute == "AnnotationDefault"
                    && let Ok(value) = read_annotation_value(&mut Reader::new(bytes), pool)
                {
                    defaults.push((name.clone(), descriptor.clone(), value));
                }
            }
        }
        Some(defaults)
    }
}

/// Whether `r` is a reflective annotation query of an `AnnotatedElement`.
pub(super) fn is_annotation_read(r: &MethodRef) -> bool {
    matches!(
        r.owner.as_str(),
        "java/lang/Class"
            | "java/lang/reflect/Field"
            | "java/lang/reflect/Method"
            | "java/lang/reflect/Constructor"
            | "java/lang/reflect/Executable"
            | "java/lang/reflect/AccessibleObject"
            | "java/lang/reflect/AnnotatedElement"
    ) && matches!(
        r.name.as_str(),
        "getAnnotation"
            | "getDeclaredAnnotation"
            | "isAnnotationPresent"
            | "getAnnotations"
            | "getDeclaredAnnotations"
            | "getAnnotationsByType"
            | "getDeclaredAnnotationsByType"
    )
}

/// The internal name of the interface `annotation` is written with.
fn annotation_interface(annotation: &Annotation) -> &str {
    annotation
        .descriptor
        .strip_prefix('L')
        .and_then(|descriptor| descriptor.strip_suffix(';'))
        .unwrap_or(&annotation.descriptor)
}

/// The enum an annotation value names a constant of. Such a constant is stored as
/// `Lpkg/Type;.NAME`; a `String` or `Class` member holds text of its own. Without
/// the member's type, that shape is taken for an enum constant.
fn enum_constant_owner<'a>(constant: &'a str, descriptor: Option<&str>) -> Option<&'a str> {
    if matches!(descriptor, Some("Ljava/lang/String;" | "Ljava/lang/Class;")) {
        return None;
    }
    constant
        .strip_prefix('L')
        .and_then(|constant| constant.split_once(";."))
        .filter(|(owner, name)| {
            !owner.contains(['(', '<', ';', '.'])
                && !name.is_empty()
                && name
                    .chars()
                    .all(|c| c.is_alphanumeric() || "_$".contains(c))
        })
        .map(|(owner, _)| owner)
}

/// Whether `descriptor` takes only primitives and `String`s and returns a `String`:
/// the shape of a concatenation that calls no code of the jar.
fn concatenates_only_values(descriptor: &str) -> bool {
    descriptor_arguments(descriptor)
        .iter()
        .all(|argument| argument.len() == 1 || argument == "Ljava/lang/String;")
        && return_desc(descriptor) == "Ljava/lang/String;"
}

/// What a member's code can put on the stack, for
/// [`Runtime::builds_only_its_own`]: whether an access can throw depends on it.
struct MemberShape {
    /// It branches, so the instruction before another need not have run before it.
    branches: bool,
    /// It loads an object of the enum other than `this` and new ones: perhaps `null`.
    held_objects: bool,
    /// It loads an array other than the one an initializer just made.
    held_arrays: bool,
}

/// The field or method the instruction at `pc` names.
fn used_member(file: &ClassFile, code: &[u8], pc: usize) -> Option<MethodRef> {
    let index = u16::from_be_bytes([*code.get(pc + 1)?, *code.get(pc + 2)?]);
    file.field_ref(index)
        .or_else(|_| file.method_ref(index))
        .ok()
}

impl MemberShape {
    fn of(
        file: &ClassFile,
        code: &[u8],
        descriptor: &str,
        own: &dyn Fn(&str) -> bool,
    ) -> Option<Self> {
        let is_own = |descriptor: &str| {
            descriptor
                .strip_prefix('L')
                .and_then(|name| name.strip_suffix(';'))
                .is_some_and(own)
        };
        let parameters = descriptor_arguments(descriptor);
        let mut shape = Self {
            branches: false,
            held_objects: parameters.iter().any(|parameter| is_own(parameter)),
            held_arrays: parameters
                .iter()
                .any(|parameter| parameter.starts_with('[')),
        };
        let mut pc = 0;
        while pc < code.len() {
            let next = pc + crate::runtime::reference_identity::instruction_length(code, pc)?;
            match code[pc] {
                0x99..=0xa8 | 0xaa | 0xab | 0xc6..=0xc9 => shape.branches = true,
                // A local may hold anything (`wide` could store one too).
                0x3a | 0x4b..=0x4e | 0xc4 => {
                    shape.held_objects = true;
                    shape.held_arrays = true;
                }
                0xb2 | 0xb4 | 0xb6..=0xb9 => {
                    let used = used_member(file, code, pc)?;
                    let pushed = result_descriptor(&used.descriptor);
                    // `$VALUES = $values()` keeps what it got.
                    let stored = code.get(next) == Some(&0xb3);
                    shape.held_objects |= is_own(pushed) && !stored;
                    shape.held_arrays |= pushed.starts_with('[') && !stored;
                }
                _ => {}
            }
            pc = next;
        }
        Some(shape)
    }
}

impl<H: Host> Runtime<'_, H> {
    /// Initialize the enums Java's annotation parser initializes on a reflective
    /// read of `receiver` (module docs): its own annotations and, for a class,
    /// each held superclass's.
    pub(super) fn initialize_reflected_annotations(
        &mut self,
        receiver: &Value,
    ) -> Result<(), NativeError> {
        let is_member = crate::runtime::host_reflect::field_of(receiver).is_some()
            || crate::runtime::host_reflect::method_of(receiver).is_some()
            || crate::runtime::host_reflect::constructor_of(receiver).is_some();
        let annotations = if is_member {
            self.reflection_annotations(receiver).unwrap_or_default()
        } else {
            let mut annotations = Vec::new();
            let mut class =
                crate::runtime::host_class::class_name(receiver).map(|name| name.replace('.', "/"));
            for _ in 0..MAX_SUPERCLASS_WALK {
                let Some(file) = class.as_deref().and_then(|name| self.class(name)) else {
                    if let Some(name) = class {
                        self.trigger_omitted_initializer(&name, "<annotations>")?;
                    }
                    break;
                };
                annotations.extend(
                    file.annotations
                        .iter()
                        .filter(|annotation| annotation.descriptor != MIXIN_ANNOTATION_DESCRIPTOR)
                        .cloned(),
                );
                class = Some(file.super_name.clone());
            }
            annotations
        };
        let mut parsed = std::collections::BTreeSet::new();
        for annotation in &annotations {
            self.initialize_annotation(annotation, &mut parsed)?;
        }
        Ok(())
    }

    /// One annotation: its interface's defaults (once per interface, as the
    /// JVM caches them), then the written values in class-file order.
    fn initialize_annotation(
        &mut self,
        annotation: &Annotation,
        parsed: &mut std::collections::BTreeSet<String>,
    ) -> Result<(), NativeError> {
        let interface = annotation_interface(annotation);
        // An interface outside the jar: its defaults and member types are unknown.
        let (defaults, members) = match self.class(interface) {
            Some(file) => (
                parsed
                    .insert(interface.to_owned())
                    .then(|| file.annotation_defaults())
                    .flatten()
                    .unwrap_or_default(),
                file.methods
                    .iter()
                    .map(|method| {
                        let descriptor = return_desc(&method.descriptor).to_owned();
                        (method.name.to_string(), descriptor)
                    })
                    .collect::<BTreeMap<_, _>>(),
            ),
            None => {
                self.trigger_omitted_initializer(interface, "<defaults>")?;
                Default::default()
            }
        };
        if self.default_order_is_observable(&defaults) {
            self.host.unknown_operand_call(&MethodRef {
                owner: interface.to_owned(),
                name: "<defaults>".to_owned(),
                descriptor: "()V".to_owned(),
            })?;
        }
        for (_, descriptor, value) in &defaults {
            self.initialize_annotation_value(value, Some(return_desc(descriptor)), parsed)?;
        }
        let written = annotation
            .order
            .iter()
            .filter_map(|name| Some((name, annotation.values.get(name)?)));
        for (name, value) in written {
            let descriptor = members.get(name).map(String::as_str);
            self.initialize_annotation_value(value, descriptor, parsed)?;
        }
        Ok(())
    }

    fn initialize_annotation_value(
        &mut self,
        value: &AnnotationValue,
        descriptor: Option<&str>,
        parsed: &mut std::collections::BTreeSet<String>,
    ) -> Result<(), NativeError> {
        match value {
            AnnotationValue::Array(items) => {
                let element = descriptor.and_then(|descriptor| descriptor.strip_prefix('['));
                for item in items {
                    self.initialize_annotation_value(item, element, parsed)?;
                }
                Ok(())
            }
            AnnotationValue::Annotation(nested) => self.initialize_annotation(nested, parsed),
            AnnotationValue::String(constant) => match enum_constant_owner(constant, descriptor) {
                Some(owner) => self.ensure_initialized(owner),
                None => Ok(()),
            },
            _ => Ok(()),
        }
    }

    /// Whether the order Java parses `defaults` in can be seen: two members or more
    /// would initialize, between them, two different enums or more whose
    /// initialization is observable.
    fn default_order_is_observable(&self, defaults: &[(String, String, AnnotationValue)]) -> bool {
        if defaults.len() < 2 {
            return false;
        }
        let mut members = 0;
        let mut enums = std::collections::BTreeSet::new();
        for (_, descriptor, value) in defaults {
            let mut found = std::collections::BTreeSet::new();
            self.pending_observable_enums(
                value,
                Some(return_desc(descriptor)),
                &mut std::collections::BTreeSet::new(),
                &mut found,
            );
            members += usize::from(!found.is_empty());
            enums.append(&mut found);
        }
        members >= 2 && enums.len() >= 2
    }

    /// The enums parsing `value` would initialize now, or find erroneous, whose
    /// initialization is observable.
    fn pending_observable_enums(
        &self,
        value: &AnnotationValue,
        descriptor: Option<&str>,
        nested_interfaces: &mut std::collections::BTreeSet<String>,
        found: &mut std::collections::BTreeSet<String>,
    ) {
        match value {
            AnnotationValue::Array(items) => {
                let element = descriptor.and_then(|descriptor| descriptor.strip_prefix('['));
                for item in items {
                    self.pending_observable_enums(item, element, nested_interfaces, found);
                }
            }
            AnnotationValue::Annotation(nested) => {
                let interface = annotation_interface(nested);
                let Some(file) = self.class(interface) else {
                    if self.is_omitted_class(interface)
                        && !self.omitted_ran(interface, "<defaults>")
                    {
                        found.insert(interface.to_owned());
                    }
                    return;
                };
                if nested_interfaces.insert(interface.to_owned()) {
                    for (_, descriptor, value) in file.annotation_defaults().unwrap_or_default() {
                        let descriptor = Some(return_desc(&descriptor));
                        self.pending_observable_enums(&value, descriptor, nested_interfaces, found);
                    }
                }
                for (name, value) in &nested.values {
                    let descriptor = file
                        .methods
                        .iter()
                        .find(|method| method.name == name.as_str())
                        .map(|method| return_desc(&method.descriptor));
                    self.pending_observable_enums(value, descriptor, nested_interfaces, found);
                }
            }
            AnnotationValue::String(constant) => {
                if let Some(owner) = enum_constant_owner(constant, descriptor)
                    && !self.initialized_classes.contains(owner)
                    && self.enum_initialization_is_observable(owner)
                {
                    found.insert(owner.to_owned());
                }
            }
            _ => {}
        }
    }

    /// Whether initializing the enum `class` can be seen by anything but reading its
    /// own constants: nobody holds it, a mixin is applied to it, a superinterface has an
    /// initializer Java runs (or is not held), or its `<clinit>` does more than build
    /// those constants.
    fn enum_initialization_is_observable(&self, class: &str) -> bool {
        let Some(file) = self.class(class) else {
            return self.is_omitted_class(class) && !self.omitted_ran(class, "");
        };
        if !self.mixins_applied_to_jar_target(class).is_empty() {
            return true;
        }
        let mut pending = file.interface_names();
        let mut seen = std::collections::BTreeSet::new();
        while let Some(interface) = pending.pop() {
            if !seen.insert(interface.clone()) {
                continue;
            }
            if let Some(file) = self.class(&interface) {
                if file.method("<clinit>", "()V").is_some()
                    && class_init::declares_default_method(file)
                {
                    return true;
                }
                pending.extend(file.interface_names());
            } else if self.is_omitted_class(&interface) && !self.omitted_ran(&interface, "") {
                return true;
            }
        }
        !self.builds_only_its_own(class, class, "<clinit>", "()V", &mut Default::default())
    }

    /// Whether `class.name descriptor`, run while the enum `enum_class` initializes,
    /// only computes values and writes the fields and arrays of the enum's own
    /// objects (its constants and their class bodies). Anything this does not
    /// recognise, a throw included, answers `false`.
    fn builds_only_its_own(
        &self,
        enum_class: &str,
        class: &str,
        name: &str,
        descriptor: &str,
        visited: &mut BTreeMap<(String, String, String), bool>,
    ) -> bool {
        let key = (class.to_owned(), name.to_owned(), descriptor.to_owned());
        // A member still being read calls itself, and may never return.
        if let Some(done) = visited.get(&key) {
            return *done;
        }
        visited.insert(key.clone(), false);
        let answer = self.member_builds_only_its_own(enum_class, class, name, descriptor, visited);
        visited.insert(key, answer);
        answer
    }

    fn member_builds_only_its_own(
        &self,
        enum_class: &str,
        class: &str,
        name: &str,
        descriptor: &str,
        visited: &mut BTreeMap<(String, String, String), bool>,
    ) -> bool {
        let Some(file) = self.class(class) else {
            return false;
        };
        let Some(method) = file.method(name, descriptor) else {
            // A class with no initializer has nothing to run.
            return name == "<clinit>";
        };
        let Some(code) = method.code.as_deref() else {
            return false;
        };
        // The enum, or the class of a constant with a body.
        let own = |owner: &str| {
            owner == enum_class
                || self
                    .class(owner)
                    .is_some_and(|file| file.super_name == enum_class)
        };
        let instance = !method.is_static();
        let Some(shape) = MemberShape::of(file, code, descriptor, &own) else {
            return false;
        };
        // The instruction before, and the one before that.
        let mut before = [None::<usize>; 2];
        let mut pc = 0;
        while pc < code.len() {
            let called = |at: Option<usize>| {
                used_member(
                    file,
                    code,
                    at.filter(|at| matches!(code[*at], 0xb2 | 0xb6))?,
                )
            };
            let on_this =
                || instance && !shape.branches && before[0].is_some_and(|at| code[at] == 0x2a);
            let operand = |width: usize| -> Option<u16> {
                code.get(pc + 1..pc + 1 + width)?
                    .iter()
                    .try_fold(0u16, |value, byte| {
                        value.checked_mul(256)?.checked_add(u16::from(*byte))
                    })
            };
            let allowed = match code[pc] {
                // Constants, locals, the stack, arithmetic that cannot throw,
                // conversions, comparisons, branches and returns.
                0x00..=0x11
                | 0x15..=0x2d
                | 0x36..=0x4e
                | 0x57..=0x6b
                | 0x6e..=0x6f
                | 0x74..=0x98
                | 0x99..=0xa7
                | 0xaa..=0xb1
                | 0xc4..=0xc8 => true,
                // Storing the elements of an array initializer.
                0x4f..=0x56 => !shape.branches && !shape.held_arrays,
                // A new array of a constant length.
                0xbc | 0xbd => {
                    !shape.branches
                        && before[0].is_some_and(|at| match code[at] {
                            0x03..=0x08 => true,
                            0x10 | 0x11 => code[at + 1] < 0x80,
                            _ => false,
                        })
                }
                // `ldc`, `ldc_w`, `ldc2_w` of a plain constant or a class literal.
                opcode @ 0x12..=0x14 => operand(if opcode == 0x12 { 1 } else { 2 })
                    .and_then(|index| file.pool.get(usize::from(index)))
                    .is_some_and(|constant| {
                        matches!(
                            constant,
                            Cp::Integer(_)
                                | Cp::Float(_)
                                | Cp::Long(_)
                                | Cp::Double(_)
                                | Cp::String(_)
                                | Cp::LossyString
                                | Cp::Class(_)
                        )
                    }),
                // `getstatic` of an own field or a JDK constant.
                0xb2 => operand(2)
                    .and_then(|index| file.field_ref(index).ok())
                    .is_some_and(|field| own(&field.owner) || field.owner.starts_with("java/")),
                // `putstatic`, and `getfield` and `putfield` of the object being made.
                opcode @ 0xb3..=0xb5 => {
                    operand(2)
                        .and_then(|index| file.field_ref(index).ok())
                        .is_some_and(|field| own(&field.owner))
                        && match opcode {
                            0xb3 => true,
                            0xb4 => on_this(),
                            _ => instance && !shape.held_objects,
                        }
                }
                // Its `name()` and `ordinal()`, and the case changes of its name or of a
                // literal.
                0xb6 => operand(2)
                    .and_then(|index| file.method_ref(index).ok())
                    .is_some_and(|call| {
                        if own(&call.owner) {
                            return matches!(call.name.as_str(), "name" | "ordinal") && on_this();
                        }
                        let locale = called(before[0])
                            .is_some_and(|field| field.owner == "java/util/Locale");
                        let text = before[usize::from(locale)];
                        call.owner == "java/lang/String"
                            && matches!(call.name.as_str(), "toLowerCase" | "toUpperCase")
                            && !shape.branches
                            && (text.is_some_and(|at| matches!(code[at], 0x12 | 0x13))
                                || called(text)
                                    .is_some_and(|got| own(&got.owner) && got.name == "name"))
                    }),
                // A constructor: `Enum`'s, or an own one that passes this test.
                0xb7 => operand(2)
                    .and_then(|index| file.method_ref(index).ok())
                    .is_some_and(|call| {
                        call.name == "<init>"
                            && (matches!(
                                call.owner.as_str(),
                                "java/lang/Enum" | "java/lang/Object"
                            ) || (own(&call.owner)
                                && self.builds_only_its_own(
                                    enum_class,
                                    &call.owner,
                                    "<init>",
                                    &call.descriptor,
                                    visited,
                                )))
                    }),
                // An own static method (`$values`), or boxing.
                0xb8 => operand(2)
                    .and_then(|index| file.method_ref(index).ok())
                    .is_some_and(|call| {
                        if own(&call.owner) {
                            return self.builds_only_its_own(
                                enum_class,
                                &call.owner,
                                &call.name,
                                &call.descriptor,
                                visited,
                            );
                        }
                        call.name == "valueOf"
                            && matches!(
                                call.owner.as_str(),
                                "java/lang/Boolean"
                                    | "java/lang/Byte"
                                    | "java/lang/Character"
                                    | "java/lang/Short"
                                    | "java/lang/Integer"
                                    | "java/lang/Long"
                                    | "java/lang/Float"
                                    | "java/lang/Double"
                            )
                            && descriptor_arguments(&call.descriptor)
                                .iter()
                                .all(|argument| argument.len() == 1)
                    }),
                // String concatenation of primitives and strings.
                0xba => operand(2)
                    .and_then(|index| {
                        let descriptor = file.invoke_dynamic_descriptor(index).ok()?;
                        Some((descriptor, file.string_concat_recipe(index)?))
                    })
                    .is_some_and(|(descriptor, (recipe, constants))| {
                        let marks = |mark| recipe.chars().filter(|c| *c == mark).count();
                        // `makeConcat` has no recipe.
                        concatenates_only_values(&descriptor)
                            && (recipe.is_empty()
                                || marks('\u{1}') == descriptor_arguments(&descriptor).len()
                                    && marks('\u{2}') == constants.len())
                    }),
                // `new` of an own class, whose initializer passes this test.
                0xbb => operand(2)
                    .and_then(|index| class_name(&file.pool, index).ok())
                    .is_some_and(|created| {
                        own(&created)
                            && (created == enum_class
                                || self.builds_only_its_own(
                                    enum_class, &created, "<clinit>", "()V", visited,
                                ))
                    }),
                _ => false,
            };
            let Some(length) = crate::runtime::reference_identity::instruction_length(code, pc) else {
                return false;
            };
            if !allowed {
                return false;
            }
            before = [Some(pc), before[0]];
            pc += length;
        }
        true
    }

    /// The value an annotation member call answers: the use site's value, else
    /// the annotation interface's default, converted to the member's type.
    /// `None` when neither exists (an annotation outside the jar).
    pub(super) fn annotation_member_value(
        &mut self,
        annotation: &Annotation,
        r: &MethodRef,
    ) -> Result<Option<Value>, NativeError> {
        let value = match annotation.values.get(&r.name) {
            Some(value) => value.clone(),
            None => {
                let interface = annotation
                    .descriptor
                    .strip_prefix('L')
                    .and_then(|descriptor| descriptor.strip_suffix(';'))
                    .unwrap_or(&annotation.descriptor);
                match self
                    .class(interface)
                    .and_then(|file| file.annotation_default(&r.name))
                {
                    Some(value) => value,
                    None => return Ok(None),
                }
            }
        };
        self.annotation_value(&value, return_desc(&r.descriptor), annotation, r)
            .map(Some)
    }

    fn annotation_value(
        &mut self,
        value: &AnnotationValue,
        descriptor: &str,
        annotation: &Annotation,
        r: &MethodRef,
    ) -> Result<Value, NativeError> {
        let outside = || {
            NativeError::Metadata(format!(
                "annotation {}#{}{} is outside the bounded annotation value model",
                annotation.descriptor, r.name, r.descriptor
            ))
        };
        Ok(match (value, descriptor) {
            (AnnotationValue::Array(items), element) if element.starts_with('[') => {
                let element = &element[1..];
                let values = items
                    .iter()
                    .map(|item| self.annotation_value(item, element, annotation, r))
                    .collect::<Result<Vec<_>, _>>()?;
                // The member's own array type (`descriptor`, `[Ljava/lang/String;`).
                self.new_array_value(descriptor, values)
            }
            (AnnotationValue::String(class), "Ljava/lang/Class;") => {
                // The class's `Class` object (#156 P13b1). `V` is `void.class`;
                // a primitive is keyed by its name, as the wrapper `TYPE`s are.
                crate::runtime::host_class::class_value(match class.as_str() {
                    "V" => "void",
                    "Z" => "boolean",
                    "B" => "byte",
                    "C" => "char",
                    "S" => "short",
                    "I" => "int",
                    "J" => "long",
                    "F" => "float",
                    "D" => "double",
                    other => other
                        .strip_prefix('L')
                        .and_then(|name| name.strip_suffix(';'))
                        .unwrap_or(other),
                })
            }
            (AnnotationValue::String(text), "Ljava/lang/String;") => Value::Ref(Some(text.clone())),
            // Any other reference type holding a string is an enum constant,
            // stored as `Lpkg/Type;.NAME`.
            (AnnotationValue::String(constant), object) if object.starts_with('L') => {
                let (owner, name) = constant.rsplit_once(";.").ok_or_else(outside)?;
                let owner = owner.strip_prefix('L').unwrap_or(owner);
                // Reading a constant initializes its enum, also one outside every jar.
                self.ensure_initialized(owner)?;
                if self.has_class(owner) {
                    let field = MethodRef {
                        owner: owner.to_owned(),
                        name: name.to_owned(),
                        descriptor: format!("L{owner};"),
                    };
                    self.static_fields
                        .get(&Self::static_field_key(&field))
                        .cloned()
                        .unwrap_or(Value::Ref(None))
                } else {
                    Value::Ref(Some(format!("enum/{owner}/{name}")))
                }
            }
            (AnnotationValue::Bool(value), _) => Value::Int(i32::from(*value)),
            (AnnotationValue::Int(value), _) => Value::Int(*value),
            (AnnotationValue::Long(value), _) => Value::Long(*value),
            (AnnotationValue::Float(value), _) => Value::Float(*value),
            (AnnotationValue::Annotation(nested), _) => {
                self.annotation_proxy(Some((**nested).clone()))
            }
            _ => return Err(outside()),
        })
    }
}
