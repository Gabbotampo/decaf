//! fastutil sets and maps that keep no insertion order.
//!
//! The host models every fastutil collection on an insertion-ordered one, which
//! is the order of the linked and array classes only. An open-hash, tree (RB,
//! AVL) or `Reference` open-hash collection of two or more entries iterates in
//! another order, so a call that shows its order is counted. The order is a
//! function of the collection's runtime class alone: nothing is stored.
//!
//! A walk is counted as an order read (`Host::count_order_read`): an ordinary
//! counted call for every verdict and report. The call still runs on real
//! values, so it is no neutral answer (`Host::neutral_answers`) and taints
//! nothing. What the walk hands out can be kept anywhere in the jar's state, so
//! every result of that host after it carries the count too: it is counted again
//! as each jar execution starts (`Host::carry_order_read`), and a result that
//! runs no jar code counts it as well (`block_use::unknown_calls_since`).
//!
//! A call whose answer is the one element the order picks has no real value to
//! run on: it is answered as any other counted call. [`picks_by_order`] names
//! the members; `findFirst`/`findAny` of a stream over such a collection are the
//! same pick (`stream_pipeline.rs`). `iterator().next()` is a loop's call and
//! stays with the walks.
//!
//! One pick has a value without the order's help: the first or last key of an RB
//! or AVL tree in natural order is the least or greatest key it holds. Such a
//! tree (its own class, made with no argument or a `null` comparator) is marked
//! when it is made (`CollectionStore`), and answers when every key has an order
//! the runtime knows: all plain `String`s, or all boxes of one class.
//!
//! Only a call instruction is answered. A method reference's or handle's answer
//! is not always boxed on its way out (`Optional.map(CharRBTreeSet::lastChar)`),
//! so those picks stay counted.

use std::cmp::Ordering;

use crate::runtime::{
    Boxed, MAX_SUPERCLASS_WALK, MethodRef, NativeError, Runtime, Value, callback_marker,
    expect_ref, jar_object,
};

/// The key types of fastutil's trees: the name in the class, the package, and
/// the box class and primitive descriptor of a primitive key. `None` for
/// `Object` trees, whose keys say their class.
type TreeKey = (
    &'static str,
    &'static str,
    Option<(&'static str, &'static str)>,
);

const TREE_KEYS: [TreeKey; 8] = [
    ("Byte", "bytes", Some(("java/lang/Byte", "B"))),
    ("Char", "chars", Some(("java/lang/Character", "C"))),
    ("Short", "shorts", Some(("java/lang/Short", "S"))),
    ("Int", "ints", Some(("java/lang/Integer", "I"))),
    ("Long", "longs", Some(("java/lang/Long", "J"))),
    ("Float", "floats", Some(("java/lang/Float", "F"))),
    ("Double", "doubles", Some(("java/lang/Double", "D"))),
    ("Object", "objects", None),
];

/// The key type of the fastutil RB or AVL tree `class`, and whether it is a map.
/// A `2Reference` map is left out.
fn fastutil_tree(class: &str) -> Option<(TreeKey, bool)> {
    let (package, name) = class
        .strip_prefix("it/unimi/dsi/fastutil/")?
        .split_once('/')?;
    let key = TREE_KEYS.into_iter().find(|key| key.1 == package)?;
    let rest = name.strip_prefix(key.0)?;
    if matches!(rest, "RBTreeSet" | "AVLTreeSet") {
        return Some((key, false));
    }
    let value = rest.strip_prefix('2')?;
    let value = value
        .strip_suffix("RBTreeMap")
        .or_else(|| value.strip_suffix("AVLTreeMap"))?;
    (value == "Boolean" || TREE_KEYS.iter().any(|key| key.0 == value)).then_some((key, true))
}

/// Which end of the tree `r` picks, as how the wanted key compares to the
/// others: `first`/`last` and their primitive forms, a map's `...Key`, a set's
/// `getFirst`/`getLast`.
fn tree_end(r: &MethodRef, key: TreeKey, map: bool) -> Option<Ordering> {
    let name = if map {
        r.name.strip_suffix("Key")?
    } else {
        match r.name.as_str() {
            "getFirst" => "first",
            "getLast" => "last",
            name => name,
        }
    };
    let (end, form) = match name.strip_prefix("first") {
        Some(form) => (Ordering::Less, form),
        None => (Ordering::Greater, name.strip_prefix("last")?),
    };
    let returned = r.descriptor.strip_prefix("()")?;
    let fits = match key.2 {
        _ if form.is_empty() => returned.starts_with('L'),
        Some((_, primitive)) => form == key.0 && returned == primitive,
        None => false,
    };
    fits.then_some(end)
}

/// Whether `value` is a `NaN` key.
fn is_nan(value: &Value) -> bool {
    match value {
        Value::Float(value) => value.is_nan(),
        Value::Boxed(Boxed::Float(bits)) => f32::from_bits(*bits).is_nan(),
        _ => false,
    }
}

/// `compareTo` of two keys of one class. Java puts every `NaN` above the other
/// keys, whatever its sign bit.
fn compare_keys(a: &Value, b: &Value) -> Result<Ordering, NativeError> {
    Ok(match (is_nan(a), is_nan(b)) {
        (false, false) => crate::runtime::jdk_stream::natural_compare(a, b)?.cmp(&0),
        (a, b) => a.cmp(&b),
    })
}

/// Whether `class` is a fastutil set or map that iterates in an order other than
/// insertion order.
fn unordered_class(class: &str) -> bool {
    matches!(
        crate::runtime::library_dispatch::fastutil_kind(class),
        Some("map" | "set")
    ) && !class.contains("Linked")
        && !class.ends_with("ArrayMap")
        && !class.ends_with("ArraySet")
}

/// Whether the member's answer is one element, key or entry that the iteration
/// order picks: `firstKey`, `lastInt`, `getFirst`, `pollFirstEntry`, ...
fn picks_by_order(name: &str) -> bool {
    let rest = ["get", "poll", "remove"]
        .iter()
        .find_map(|verb| name.strip_prefix(verb))
        .unwrap_or(name);
    let Some(rest) = ["First", "Last", "first", "last"]
        .iter()
        .find_map(|end| rest.strip_prefix(end))
    else {
        return false;
    };
    // fastutil's primitive forms, then the map's key or entry.
    let primitive = rest
        .strip_suffix("Key")
        .or_else(|| rest.strip_suffix("Entry"))
        .unwrap_or(rest);
    matches!(
        primitive,
        "" | "Boolean" | "Byte" | "Short" | "Char" | "Int" | "Long" | "Float" | "Double"
    )
}

/// Whether a member of an unordered collection answers the same in every
/// iteration order. A map's views are free to take: they are read as the map is.
fn order_free_member(name: &str) -> bool {
    // fastutil's primitive forms: `getInt`, `removeBoolean`, `addObject`.
    let base = [
        "Object",
        "Reference",
        "Boolean",
        "Byte",
        "Short",
        "Char",
        "Int",
        "Long",
        "Float",
        "Double",
    ]
    .iter()
    .find_map(|suffix| name.strip_suffix(suffix))
    .unwrap_or(name);
    crate::runtime::hash_collections::order_insensitive(base)
        || name.starts_with("compute")
        || name.starts_with("merge")
        || name.ends_with("EntrySet")
        || matches!(
            name,
            "keySet"
                | "entrySet"
                | "values"
                | "addTo"
                | "rem"
                | "size64"
                | "defaultReturnValue"
                | "trim"
                | "ensureCapacity"
                | "getClass"
        )
}

/// Whether the call keeps or looks up a collection it is given without reading
/// its order. Any call not named here counts.
fn keeps_argument(r: &MethodRef) -> bool {
    matches!(
        r.name.as_str(),
        "add"
            | "addFirst"
            | "addLast"
            | "offer"
            | "offerFirst"
            | "offerLast"
            | "push"
            | "set"
            | "setValue"
            | "put"
            | "putFirst"
            | "putLast"
            | "putIfAbsent"
            | "computeIfAbsent"
            | "computeIfPresent"
            | "compute"
            | "merge"
            | "get"
            | "getOrDefault"
            | "contains"
            | "containsKey"
            | "containsValue"
            | "containsAll"
            | "remove"
            | "removeAll"
            | "retainAll"
            | "equals"
            | "hashCode"
            | "identityHashCode"
            | "isEmpty"
            | "size"
            | "of"
            | "ofNullable"
            | "entry"
            | "requireNonNull"
            | "requireNonNullElse"
            | "isNull"
            | "nonNull"
            // `Optional.orElse`, `Map.replace`, `List.indexOf`: stored or
            // compared with `equals`.
            | "orElse"
            | "replace"
            | "indexOf"
            | "lastIndexOf"
            | "accept"
            | "apply"
            | "test"
            | "unmodifiableCollection"
            | "unmodifiableMap"
            | "unmodifiableSet"
            | "synchronizedCollection"
            | "synchronizedMap"
            | "synchronizedSet"
    ) || (r.name == "<init>"
        && (unordered_class(&r.owner)
            || matches!(
                r.owner.as_str(),
                "java/util/AbstractMap$SimpleEntry"
                    | "java/util/AbstractMap$SimpleImmutableEntry"
                    | "java/util/concurrent/atomic/AtomicReference"
                    | "java/lang/ref/WeakReference"
                    | "java/lang/ref/SoftReference"
            )))
}

impl<H: crate::runtime::Host> Runtime<'_, H> {
    /// The fastutil class `value` is or extends.
    fn fastutil_class(&self, value: &Value) -> Option<String> {
        let mut class = jar_object::marker_class(expect_ref(value)?)?;
        for _ in 0..MAX_SUPERCLASS_WALK {
            if class.starts_with("it/unimi/dsi/fastutil/") {
                return Some(class.to_owned());
            }
            class = &self.class(class)?.super_name;
        }
        None
    }

    /// Mark the tree `receiver` that the constructor `r` makes in natural order.
    /// A jar's subclass is not one: it may override what a pick reads.
    pub(crate) fn note_natural_tree(&mut self, r: &MethodRef, receiver: &Value, args: &[Value]) {
        let natural = r.descriptor == "()V"
            || r.descriptor == "(Ljava/util/Comparator;)V" && args == [Value::Ref(None)];
        let own = expect_ref(receiver).and_then(|marker| jar_object::marker_class(marker))
            == Some(r.owner.as_str());
        if !natural || !own || fastutil_tree(&r.owner).is_none() {
            return;
        }
        // A set gets its list here, so that an empty one is known to be empty.
        if !self.host.holds_collection(receiver) {
            self.host.register_mutable_collection(receiver, "set");
        }
        self.host.mark_natural_tree(receiver);
    }

    /// The box class of a key whose natural order is known. A `String` with
    /// U+FFFD may stand for a lone surrogate, which orders elsewhere.
    fn key_class(&self, key: &Value) -> Option<&'static str> {
        if self.is_counted_string(key) {
            return None;
        }
        match key {
            Value::Int(_) => Some("java/lang/Integer"),
            Value::Long(_) => Some("java/lang/Long"),
            Value::Float(_) => Some("java/lang/Double"),
            Value::Boxed(boxed) => Some(boxed.class()),
            Value::Ref(Some(text))
                if crate::runtime::value_class::is_plain_string(text) && !text.contains('\u{fffd}') =>
            {
                Some("java/lang/String")
            }
            _ => None,
        }
    }

    /// The key `r` picks from a marked tree, or from the `keySet()` of a marked
    /// map: the least or greatest it holds, or Java's `NoSuchElementException`
    /// when it holds none. `None` when `r` is no such pick, or a key's order is
    /// not known.
    fn natural_tree_pick(
        &mut self,
        r: &MethodRef,
        receiver: &Value,
    ) -> Result<Option<Value>, NativeError> {
        let Some(marker) = expect_ref(receiver) else {
            return Ok(None);
        };
        // A `keySet()` is read from its map, which is what the host keeps current.
        let keys_of = (self.host.view_copy_kind(marker).as_deref() == Some("keySet"))
            .then(|| self.host.view_copy_source(marker))
            .flatten()
            .map(|source| jar_object::stored_value(&source));
        let tree = keys_of.as_ref().unwrap_or(receiver);
        if !self.host.is_natural_tree(tree) || self.runs_jar_method(r, Some(receiver)) {
            return Ok(None);
        }
        let Some((key, map)) = expect_ref(tree)
            .and_then(|marker| jar_object::marker_class(marker))
            .and_then(fastutil_tree)
        else {
            return Ok(None);
        };
        // A map's `keySet()` picks as a set does.
        let Some(end) = tree_end(r, key, map && keys_of.is_none()) else {
            return Ok(None);
        };
        if self.collection_uncertain(tree) {
            return Ok(None);
        }
        let Some(entries) = self.host.mutable_collection_entries(tree) else {
            return Ok(None);
        };
        let mut class = key.2.map(|(class, _)| class);
        let mut picked: Option<&Value> = None;
        for candidate in entries.iter().step_by(if map { 2 } else { 1 }) {
            let Some(own) = self.key_class(candidate) else {
                return Ok(None);
            };
            if *class.get_or_insert(own) != own {
                return Ok(None);
            }
            if let Some(held) = picked
                && compare_keys(candidate, held)? != end
            {
                continue;
            }
            picked = Some(candidate);
        }
        match picked {
            // A primitive form hands out the key unboxed.
            Some(picked) => Ok(Some(crate::runtime::lambda_boxing::unbox_result(
                &r.descriptor,
                picked.clone(),
            ))),
            None => Err(NativeError::UncaughtException {
                class: "java/util/NoSuchElementException".into(),
                message: None,
                frame: None,
            }),
        }
    }

    /// The unordered fastutil collection `value` is, or is a view or wrapper
    /// of, with the number of values the host keeps for each of its entries.
    /// Only classes are looked at, not the contents.
    fn unordered_fastutil(&self, value: &Value) -> Option<(Value, usize)> {
        if !matches!(value, Value::Host(_)) {
            return None;
        }
        let (mut root, _) = self.root_map_of_view(value.clone());
        if let Some(source) =
            expect_ref(&root).and_then(|marker| self.host.view_copy_source(marker))
        {
            root = self.root_map_of_view(jar_object::stored_value(&source)).0;
        }
        let class = self
            .fastutil_class(&root)
            .filter(|class| unordered_class(class))?;
        // A map's entries are its keys and values.
        let width = match crate::runtime::library_dispatch::fastutil_kind(&class) {
            Some("map") => 2,
            _ => 1,
        };
        Some((root, width))
    }

    /// Whether a collection of [`Self::unordered_fastutil`] holds two or more
    /// entries, so that it has an order. Its length is read, not its elements.
    fn has_an_order(&self, (root, width): &(Value, usize)) -> bool {
        self.host
            .collection_len(root)
            .is_some_and(|len| len >= 2 * width)
    }

    /// [`Self::unordered_fastutil`] of two or more entries.
    pub(crate) fn fastutil_order_unknown(&self, value: &Value) -> bool {
        self.unordered_fastutil(value)
            .is_some_and(|collection| self.has_an_order(&collection))
    }

    /// Whether the call runs a jar's own method, whose calls are looked at.
    fn runs_jar_method(&self, r: &MethodRef, receiver: Option<&Value>) -> bool {
        self.jar_method_owner(&r.owner, &r.name, &r.descriptor)
            .is_some_and(|owner| !owner.starts_with("it/unimi/"))
            // A jar object behind `ToIntFunction`, `Comparator`, ...
            || (crate::runtime::is_jdk_functional_method(r)
                && receiver.is_some_and(|value| {
                    matches!(
                        self.jvm_selected_jar_body(r, 0xb9, Some(value)),
                        Ok(Some(_))
                    )
                }))
    }

    /// The calls counted for an order their operands show: a fastutil
    /// collection's, unless an anchor already replaced the call, then an
    /// identity set's (`count_identity_set_operand`). Out of line, so the
    /// recursive call instruction holds one step for both.
    #[inline(never)]
    pub(crate) fn count_order_operands(
        &mut self,
        r: &MethodRef,
        receiver: Option<&Value>,
        args: &[Value],
        replaced: bool,
    ) -> Result<Option<Value>, NativeError> {
        if !replaced {
            if let Some(receiver) = receiver
                && picks_by_order(&r.name)
                && let Some(key) = self.natural_tree_pick(r, receiver)?
            {
                return Ok(Some(key));
            }
            if let Some(value) = self.count_fastutil_order(r, receiver, args)? {
                return Ok(Some(value));
            }
        }
        self.count_identity_set_operand(r, receiver, args)
    }

    /// Count `r` where it shows the order of an unordered fastutil collection:
    /// a member of one, or a library call given one. A member that answers the
    /// element the order picks ([`picks_by_order`]) is not run: its counted answer
    /// is returned.
    pub(crate) fn count_fastutil_order(
        &mut self,
        r: &MethodRef,
        receiver: Option<&Value>,
        args: &[Value],
    ) -> Result<Option<Value>, NativeError> {
        // The values before the names: most calls are given no such collection.
        let own = receiver.and_then(|value| self.unordered_fastutil(value));
        let given: Vec<(Value, usize)> = args
            .iter()
            .filter_map(|value| self.unordered_fastutil(value))
            .collect();
        if own.is_none() && given.is_empty() {
            return Ok(None);
        }
        if picks_by_order(&r.name)
            && own.as_ref().is_some_and(|own| self.has_an_order(own))
            && !self.runs_jar_method(r, receiver)
        {
            return self.counted_unknown(r).map(Some);
        }
        let reads_receiver = r.name != "<init>" && !order_free_member(&r.name);
        let reads_arguments = !keeps_argument(r)
            // A lambda or method reference only hands its arguments on: the
            // target's call is looked at when it runs (`invoke_callback_body`).
            && receiver.and_then(callback_marker::callback_text).is_none()
            // Filling an unordered collection: its own reads are counted.
            && !(matches!(r.name.as_str(), "putAll" | "addAll")
                && receiver
                    .and_then(|value| self.fastutil_class(value))
                    .is_some_and(|class| unordered_class(&class)));
        let read: Vec<(Value, usize)> = own
            .filter(|_| reads_receiver)
            .into_iter()
            .chain(given.into_iter().filter(|_| reads_arguments))
            .collect();
        // The classes and the method before the contents.
        if !read.is_empty()
            && !self.runs_jar_method(r, receiver)
            && read.iter().any(|collection| self.has_an_order(collection))
        {
            self.host.count_order_read(r)?;
        }
        Ok(None)
    }
}
