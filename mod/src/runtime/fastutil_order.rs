//! fastutil sets and maps that keep no insertion order.
//!
//! The host models every fastutil collection on an insertion-ordered one, which
//! is the order of the linked and array classes only. An open-hash, tree (RB,
//! AVL) or `Reference` open-hash collection of two or more entries iterates in
//! another order, so a call that shows its order is counted. The order is a
//! function of the collection's runtime class alone: nothing is stored.

use crate::runtime::{MAX_SUPERCLASS_WALK, MethodRef, NativeError, Runtime, Value, expect_ref, jar_object};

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

    /// Whether `value` is an unordered fastutil collection, or a view or wrapper
    /// of one, holding two or more entries.
    pub(crate) fn fastutil_order_unknown(&self, value: &Value) -> bool {
        if !matches!(value, Value::Host(_)) {
            return false;
        }
        let (mut root, _) = self.root_map_of_view(value.clone());
        if let Some(source) =
            expect_ref(&root).and_then(|marker| self.host.view_copy_source(marker))
        {
            root = self.root_map_of_view(jar_object::stored_value(&source)).0;
        }
        let Some(class) = self
            .fastutil_class(&root)
            .filter(|class| unordered_class(class))
        else {
            return false;
        };
        // A map's entries are its keys and values.
        let width = match crate::runtime::library_dispatch::fastutil_kind(&class) {
            Some("map") => 2,
            _ => 1,
        };
        self.collection_elements(&root)
            .is_ok_and(|elements| elements.len() >= 2 * width)
    }

    /// Count `r` where it shows the order of an unordered fastutil collection:
    /// a member of one, or a library call given one.
    pub(crate) fn count_fastutil_order(
        &mut self,
        r: &MethodRef,
        receiver: Option<&Value>,
        args: &[Value],
    ) -> Result<(), NativeError> {
        let member = r.name != "<init>"
            && !order_free_member(&r.name)
            && receiver.is_some_and(|value| self.fastutil_order_unknown(value));
        let argument = !member
            && !keeps_argument(r)
            // Filling an unordered collection: its own reads are counted.
            && !(matches!(r.name.as_str(), "putAll" | "addAll")
                && receiver
                    .and_then(|value| self.fastutil_class(value))
                    .is_some_and(|class| unordered_class(&class)))
            && args.iter().any(|value| self.fastutil_order_unknown(value));
        // A jar's own method is run, and the calls in it are looked at.
        if (member || argument)
            && self
                .jar_method_owner(&r.owner, &r.name, &r.descriptor)
                .is_none_or(|owner| owner.starts_with("it/unimi/"))
        {
            self.host.unknown_operand_call(r)?;
        }
        Ok(())
    }
}
