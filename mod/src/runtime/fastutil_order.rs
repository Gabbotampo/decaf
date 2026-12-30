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

use crate::runtime::{
    MAX_SUPERCLASS_WALK, MethodRef, NativeError, Runtime, Value, callback_marker, expect_ref,
    jar_object,
};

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
        if !replaced && let Some(value) = self.count_fastutil_order(r, receiver, args)? {
            return Ok(Some(value));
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
