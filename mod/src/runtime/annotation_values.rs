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
//! `HotSpot`'s method table, which no class file fixes; declaration order
//! reversed is what a fresh JVM usually shows.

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
        let interface = annotation
            .descriptor
            .strip_prefix('L')
            .and_then(|descriptor| descriptor.strip_suffix(';'))
            .unwrap_or(&annotation.descriptor);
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
            None => Default::default(),
        };
        for (_, descriptor, value) in defaults.iter().rev() {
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
            // An enum constant is stored as `Lpkg/Type;.NAME`; a `String` or
            // `Class` member holds text of its own. Without the member's type,
            // that shape is taken for an enum constant.
            AnnotationValue::String(constant)
                if !matches!(descriptor, Some("Ljava/lang/String;" | "Ljava/lang/Class;")) =>
            {
                match constant
                    .strip_prefix('L')
                    .and_then(|constant| constant.split_once(";."))
                    .filter(|(owner, name)| {
                        !owner.contains(['(', '<', ';', '.'])
                            && !name.is_empty()
                            && name
                                .chars()
                                .all(|c| c.is_alphanumeric() || "_$".contains(c))
                    }) {
                    Some((owner, _)) => self.ensure_initialized(owner),
                    None => Ok(()),
                }
            }
            _ => Ok(()),
        }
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
