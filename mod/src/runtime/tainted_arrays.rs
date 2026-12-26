//! Arrays an opaque callee may have written (#712). The reachability walk
//! (`reachable_taint.rs`) marks every array it reaches, and the array keeps the
//! mark per element (`array_data.rs`): an element is unknown until the program
//! stores it again. A read by bytecode is counted here as the
//! `java.lang.reflect.Array` getter it stands for, a read by a modelled call as
//! that call, and a copy carries the marks to its target.

use super::*;

/// The flags of a `static final` field the compiler made: `$VALUES`, a
/// `$SwitchMap$…`. Only its class initializer writes such an array.
const COMPILER_STATIC: u16 = 0x0008 | 0x0010 | 0x1000;

/// `<text object>|<this>`: a `String` or builder made from unknown elements. The
/// host's neutral answer for its length or a character would look real.
const ARRAY_TEXT: &str = "|<text-of-changed-array>";

/// The elements of a copied range that the source could not vouch for, as
/// offsets into the range, with the call that may have written them.
pub(crate) type ChangedRange = Option<(MethodRef, Vec<usize>)>;

impl<H: Host> Runtime<'_, H> {
    /// `call` may have written the array `key`.
    pub(crate) fn taint_array(&mut self, key: &str, call: &MethodRef) {
        let Some(data) = self.arrays.get_mut(key) else {
            return;
        };
        if data.len() == 0 {
            return;
        }
        data.taint(call);
        self.heap_flags |= heap::HEAP_FLAG_UNCERTAIN_COLLECTION;
        // Its views and their iterators hold copies of the elements.
        self.push_array_views(key);
    }

    /// The arrays held by compiler-made static fields, which no callee writes.
    pub(crate) fn compiler_static_arrays(&self) -> BTreeSet<String> {
        self.static_fields
            .iter()
            .filter_map(|(field, value)| {
                let key = host_array::array_key(value)?;
                let (owner, member) = field.split_once('#')?;
                self.class(owner)?
                    .fields
                    .iter()
                    .any(|declared| {
                        declared.access & COMPILER_STATIC == COMPILER_STATIC
                            && member.strip_prefix(&*declared.name) == Some(&*declared.descriptor)
                    })
                    .then(|| key.to_owned())
            })
            .collect()
    }

    pub(crate) fn holds_unknown_elements(&self, value: &Value) -> bool {
        host_array::array_key(value)
            .and_then(|key| self.arrays.get(key))
            .is_some_and(|data| data.tainted_by().is_some())
    }

    /// Whether an array `value` holds, at any depth, has unknown elements.
    fn holds_unknown_elements_deeply(&self, value: &Value, seen: &mut BTreeSet<String>) -> bool {
        let Some(key) = host_array::array_key(value) else {
            return false;
        };
        let Some(data) = self.arrays.get(key) else {
            return false;
        };
        data.tainted_by().is_some()
            || (seen.insert(key.to_owned())
                && data
                    .references()
                    .iter()
                    .any(|element| self.holds_unknown_elements_deeply(element, seen)))
    }

    /// Whether `collection` is a view of an array with unknown elements.
    #[inline(never)]
    pub(crate) fn views_tainted_array(&self, collection: &Value) -> bool {
        expect_ref(collection)
            .and_then(|marker| self.host.array_view_of(marker))
            .and_then(|(array, _, _, _)| self.arrays.get(&array))
            .is_some_and(|data| data.tainted_by().is_some())
    }

    /// A view of a tainted array was written through: store what was written,
    /// not the unknown values the view was given for the other elements.
    /// `false` when the array is not tainted.
    #[inline(never)]
    pub(crate) fn pull_into_tainted_array(
        &mut self,
        array: &str,
        offset: usize,
        values: &[Value],
    ) -> bool {
        if self
            .arrays
            .get(array)
            .is_none_or(|data| data.tainted_by().is_none())
        {
            return false;
        }
        if let Some(data) = self.array_data_mut(array) {
            for (index, value) in (offset..).zip(values) {
                if !(data.possibly_changed(index) && is_unknown_value(value)) {
                    data.store(index, value.clone());
                }
            }
        }
        true
    }

    /// Bytecode loaded an unknown element with the `xaload` `op`.
    #[inline(never)]
    #[cold]
    pub(crate) fn count_changed_element_read(
        &mut self,
        op: u8,
        boolean_array: bool,
    ) -> Result<Value, NativeError> {
        let (name, element) = match op {
            0x2e => ("getInt", "I"),
            0x2f => ("getLong", "J"),
            0x30 => ("getFloat", "F"),
            0x31 => ("getDouble", "D"),
            0x33 if boolean_array => ("getBoolean", "Z"),
            0x33 => ("getByte", "B"),
            0x34 => ("getChar", "C"),
            0x35 => ("getShort", "S"),
            _ => ("get", "Ljava/lang/Object;"),
        };
        self.host.refused_call(&MethodRef {
            owner: "java/lang/reflect/Array".into(),
            name: name.into(),
            descriptor: format!("(Ljava/lang/Object;I){element}"),
        })
    }

    /// Which of `length` elements of `source` from `from` are unknown. Taken
    /// before the copy stores anything: the ranges may overlap.
    pub(crate) fn changed_range(&self, source: &Value, from: usize, length: usize) -> ChangedRange {
        let data = self.arrays.get(host_array::array_key(source)?)?;
        let call = data.tainted_by()?;
        let changed: Vec<usize> = (0..length)
            .filter(|offset| data.possibly_changed(from + offset))
            .collect();
        (!changed.is_empty()).then(|| (call.clone(), changed))
    }

    /// A copy of `range` was stored in `target` from `to`: those elements of
    /// the copy are unknown too.
    pub(crate) fn mark_copied_range(&mut self, target: &str, to: usize, range: &ChangedRange) {
        let Some((call, changed)) = range else {
            return;
        };
        if let Some(data) = self.array_data_mut(target) {
            for offset in changed {
                data.mark_changed(to + offset, call);
            }
            self.heap_flags |= heap::HEAP_FLAG_UNCERTAIN_COLLECTION;
        }
    }

    /// Whether this modelled call reads an element that is unknown.
    fn reads_unknown_elements(
        &self,
        r: &MethodRef,
        receiver: Option<&Value>,
        args: &[Value],
    ) -> bool {
        // A live stream over such an array, at an operation that does more
        // than build the next stream.
        if let Some(marker) = receiver.and_then(expect_ref)
            && self.is_live_stream(marker)
            && !return_desc(&r.descriptor).ends_with("Stream;")
            && self
                .array_source_of(self.pipelines.root_stream(marker))
                .is_some_and(|array| self.holds_unknown_elements(array))
        {
            return true;
        }
        let deep = r.name.starts_with("deep")
            && matches!(r.owner.as_str(), "java/util/Arrays" | "java/util/Objects");
        let parameters = jdk_string_builder::parameters(&r.descriptor);
        args.iter()
            .zip(parameters)
            .enumerate()
            .any(|(index, (value, parameter))| {
                (deep && self.holds_unknown_elements_deeply(value, &mut BTreeSet::new()))
                    || (self.holds_unknown_elements(value) && reads_elements(r, index, parameter))
            })
    }

    /// Whether a jar method's bytecode answers this call: it reads element by
    /// element, so the call itself reads nothing.
    fn answered_by_jar_body(&self, r: &MethodRef, op: u8, receiver: Option<&Value>) -> bool {
        !matches!(self.jvm_selected_jar_body(r, op, receiver), Ok(None))
            || self
                .dispatch_owner(r, op, receiver)
                .is_some_and(|(owner, jar)| {
                    jar && !self.host.models_class(&owner)
                        && !jvm_dispatch::library_modelled(&owner)
                        && self
                            .class(&owner)
                            .and_then(|class| class.method(&r.name, &r.descriptor))
                            .is_some_and(|method| method.code.is_some())
                })
    }

    /// A modelled call that reads an unknown element is counted instead of
    /// being modelled; `None` for any other call.
    #[inline(never)]
    pub(crate) fn dispatch_tainted_array_call(
        &mut self,
        r: &MethodRef,
        op: u8,
        receiver: Option<&Value>,
        args: &[Value],
    ) -> Result<Option<Value>, NativeError> {
        if !self.reads_unknown_elements(r, receiver, args)
            || self.answered_by_jar_body(r, op, receiver)
        {
            return Ok(None);
        }
        let value = self.host.refused_call(r)?;
        // An object built or appended to from unknown elements has unknown
        // text and state (`dispatch_counted_string_call`).
        let appends = matches!(
            r.owner.as_str(),
            "java/lang/StringBuilder" | "java/lang/StringBuffer"
        ) && matches!(r.name.as_str(), "append" | "insert");
        if (r.name == "<init>" || appends)
            && let Some(key) = receiver.and_then(jar_object::object_key)
        {
            self.counted_strings.insert(key.to_owned());
            self.fields
                .insert(format!("{key}{ARRAY_TEXT}"), Value::Int(1));
        }
        Ok(Some(match receiver {
            Some(builder) if appends => builder.clone(),
            _ if return_desc(&r.descriptor) == "V" => Value::Void,
            _ => value,
        }))
    }

    /// A call that takes text made from unknown elements: a primitive result
    /// (`length`, `charAt`) is refused rather than answered neutrally, and a
    /// text object it builds is marked in turn. `None` for any other call.
    #[inline(never)]
    pub(crate) fn dispatch_array_text_call(
        &mut self,
        r: &MethodRef,
        receiver: Option<&Value>,
        args: &[Value],
    ) -> Result<Option<Value>, NativeError> {
        let marked = receiver.into_iter().chain(args).any(|value| {
            jar_object::object_key(value)
                .is_some_and(|key| self.fields.contains_key(&format!("{key}{ARRAY_TEXT}")))
        });
        if !marked {
            return Ok(None);
        }
        let result = return_desc(&r.descriptor);
        if !(result.starts_with(['L', '[']) || result == "V") {
            return self.host.refused_call(r).map(Some);
        }
        if (r.name == "<init>" || matches!(r.name.as_str(), "append" | "insert"))
            && let Some(key) = receiver.and_then(jar_object::object_key)
        {
            self.fields
                .insert(format!("{key}{ARRAY_TEXT}"), Value::Int(1));
        }
        Ok(None)
    }

    /// Whether this counted call only read unknown elements of primitive
    /// arrays (with `strings`, of `String[]` too): a JDK reader given nothing a
    /// jar's code could run from changes nothing.
    #[inline(never)]
    pub(crate) fn only_reads_elements(
        &self,
        r: &MethodRef,
        receiver: Option<&Value>,
        args: &[Value],
        strings: bool,
    ) -> bool {
        let reader = match r.owner.as_str() {
            "java/util/Arrays" => matches!(
                r.name.as_str(),
                "toString"
                    | "hashCode"
                    | "equals"
                    | "stream"
                    | "binarySearch"
                    | "mismatch"
                    | "compare"
                    | "compareUnsigned"
            ),
            "java/lang/String" => {
                matches!(r.name.as_str(), "<init>" | "valueOf" | "copyValueOf")
            }
            "java/lang/StringBuilder" | "java/lang/StringBuffer" => {
                matches!(r.name.as_str(), "append" | "insert")
            }
            "java/lang/reflect/Array" => r.name.starts_with("get"),
            _ => false,
        };
        let builds_on_receiver = r.name == "<init>"
            || matches!(
                r.owner.as_str(),
                "java/lang/StringBuilder" | "java/lang/StringBuffer"
            );
        reader
            && (receiver.is_none() || builds_on_receiver)
            && args.iter().any(|value| self.holds_unknown_elements(value))
            && args.iter().all(|value| match value {
                Value::Int(_)
                | Value::Long(_)
                | Value::Float(_)
                | Value::Boxed(_)
                | Value::Ref(None) => true,
                Value::Ref(Some(text)) if value_class::is_plain_string(text) => true,
                _ => host_array::array_key(value).is_some_and(|key| {
                    // `[I`, `[C`, …: elements that run no code.
                    let class = host_array::class_of_key(key);
                    class.len() == 2 || strings && class == "[Ljava/lang/String;"
                }),
            })
    }
}

/// Whether the modelled method `r` reads the elements of an array passed as its
/// argument `index`, declared as `parameter`.
fn reads_elements(r: &MethodRef, index: usize, parameter: &str) -> bool {
    match (r.owner.as_str(), r.name.as_str()) {
        // A copy carries the marks; a view and a store keep the array; these
        // handles answer through calls of their own.
        ("java/lang/System", "arraycopy")
        | ("java/util/Arrays", "asList" | "fill" | "setAll" | "parallelSetAll")
        | ("java/util/Arrays", "copyOf" | "copyOfRange")
        | ("java/lang/invoke/MethodHandle" | "java/lang/invoke/VarHandle", _)
        | ("java/io/ByteArrayInputStream", "<init>") => false,
        ("java/lang/reflect/Array", name) => name.starts_with("get") && name != "getLength",
        ("java/util/Objects", "deepEquals") => true,
        // Writers into the caller's buffer.
        (_, "read" | "readFully" | "readNBytes" | "nextBytes" | "toArray") => false,
        (_, "getChars") if index == 2 => false,
        (owner, "encode" | "decode") if index == 1 && owner.starts_with("java/util/Base64$") => {
            false
        }
        // Gson and the loggers render an array passed as an `Object`.
        (owner, _) if parameter == "Ljava/lang/Object;" => {
            owner.starts_with("com/google/gson/")
                || matches!(
                    owner,
                    "org/slf4j/Logger" | "org/apache/logging/log4j/Logger"
                )
        }
        _ => parameter.starts_with('['),
    }
}
