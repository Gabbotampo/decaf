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
//! Some walks hand out the same answer in every order and show the order only
//! through the elements' own code (`containsAll`, `equals`, `removeAll`, a
//! fill): those count where that code exists ([`Runtime::walk_is_observed`]).
//!
//! A stream reads the collection at its terminal, the host's copy at the call:
//! a change in between is counted (`stream_pipeline.rs`).

use crate::runtime::object_methods::CollectionKind;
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

    /// Whether a stream made over `collection` may read other elements at its
    /// terminal than the host copied now: any unordered fastutil collection,
    /// but an empty tree set, whose stream binds an iterator that has none.
    pub(crate) fn fastutil_stream_can_change(&self, collection: &Value) -> bool {
        self.unordered_fastutil(collection)
            .is_some_and(|(root, _)| {
                !(self.host.collection_len(&root) == Some(0)
                    && self
                        .fastutil_class(&root)
                        .is_some_and(|class| class.ends_with("TreeSet")))
            })
    }

    /// Whether `member`, walking every `step`th value of `collection`, runs
    /// code that can see the order: the `walker`'s own member, the comparisons
    /// of a sorted one, else the elements' `equals` and `hashCode`.
    fn walk_is_observed(
        &self,
        member: &str,
        walker: Option<&Value>,
        collection: &Value,
        step: usize,
    ) -> bool {
        let Ok(elements) = self.collection_elements(collection) else {
            return true;
        };
        let walked = || elements.iter().step_by(step);
        if let Some(walker) = walker {
            if self.walker_runs_jar_member(walker, member) {
                return true;
            }
            let (sorted, comparator) = self.walker_order(walker);
            let loud = || {
                walked().any(|element| !self.comparison_only_answers(comparator.as_ref(), element))
            };
            // A sorted walker only compares.
            if sorted {
                return loud();
            }
            // A priority queue, or a sorted collection not known as one.
            if comparator.is_some() && loud() {
                return true;
            }
        }
        walked().any(|element| !self.silent_equality(element, 0))
    }

    /// Whether the walk calls a member that `walker`'s jar class overrides, or,
    /// over no concrete JDK collection, has to implement.
    fn walker_runs_jar_member(&self, walker: &Value, member: &str) -> bool {
        // `AbstractSet.removeAll` calls `remove`; `containsAll` and `equals`
        // come down to `contains`.
        let called: &[&str] = match member {
            "removeAll" => &["remove"],
            _ => &["contains", "containsAll"],
        };
        self.interpreted_object_class(walker).is_some()
            && self
                .concrete_subclass_hooks(walker)
                .is_none_or(|(_, hooks)| hooks.iter().any(|hook| called.contains(&hook.as_str())))
    }

    /// Whether `walker` finds by comparing, and the comparator it holds.
    fn walker_order(&self, walker: &Value) -> (bool, Option<Value>) {
        let Some(marker) = expect_ref(walker) else {
            return (false, None);
        };
        let keys = self
            .sorted_view(marker)
            .filter(|(_, kind)| kind == "keySet");
        let (sorted, inner) = match keys {
            Some((map, _)) => (true, map),
            None => {
                let inner = jar_object::stored_value(&self.behind_unmodifiable(marker));
                let sorted = self.finds_by_order(walker)
                    || self.fastutil_class(&inner).is_some_and(|class| {
                        class.ends_with("TreeSet") || class.ends_with("TreeMap")
                    });
                (sorted, inner)
            }
        };
        let comparator =
            expect_ref(&inner).and_then(|inner| self.host.collection_comparator(inner));
        (sorted, comparator)
    }

    /// Whether a member of [`keeps_argument`], or a fill of an unordered
    /// collection, walks `given` element by element, as JDK 25 and fastutil
    /// 8.5.18 run it.
    fn walks_argument(&self, r: &MethodRef, receiver: Option<&Value>, given: &Value) -> bool {
        let sizes = |receiver: &Value| {
            Some((
                self.host.collection_len(receiver)?,
                self.host.collection_len(given)?,
            ))
        };
        match r.name.as_str() {
            "containsAll" | "addAll" | "putAll" => true,
            "<init>" => unordered_class(&r.owner),
            // `AbstractSet.equals` and fastutil's map `equals` walk the other
            // side, once the sizes agree; a JDK map walks itself.
            "equals" => receiver.is_some_and(|receiver| {
                (self.host_collection_kind(receiver) == Some(CollectionKind::Set)
                    || self.fastutil_class(receiver).is_some_and(|class| {
                        matches!(
                            crate::runtime::library_dispatch::fastutil_kind(&class),
                            Some("map" | "set")
                        )
                    }))
                    && sizes(receiver).is_some_and(|(mine, theirs)| mine == theirs)
            }),
            // A JDK set walks the argument when it is the smaller one, a
            // concurrent one always; fastutil's sets walk themselves.
            "removeAll" => receiver.is_some_and(|receiver| {
                self.host_collection_kind(receiver) == Some(CollectionKind::Set)
                    && self.fastutil_class(receiver).is_none()
                    && (sizes(receiver).is_some_and(|(mine, theirs)| mine > theirs)
                        || self
                            .host_collection_class(receiver)
                            .is_some_and(|class| class.contains("Concurrent")))
            }),
            _ => false,
        }
    }

    /// Count `a.equals(b)` where it walks the unordered fastutil collection
    /// `b` and no call of the jar's names the two: `Objects.equals`, the values
    /// of two maps, the elements of two lists.
    pub(crate) fn count_fastutil_equals(
        &mut self,
        a: &Value,
        b: &Value,
    ) -> Result<(), NativeError> {
        if a == b || !self.fastutil_order_unknown(b) {
            return Ok(());
        }
        let r = MethodRef {
            owner: "java/util/Set".into(),
            name: "equals".into(),
            descriptor: "(Ljava/lang/Object;)Z".into(),
        };
        if self.walks_argument(&r, Some(a), b) && self.walk_is_observed(&r.name, Some(a), b, 1) {
            self.host.count_order_read(&r)?;
        }
        Ok(())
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
    #[inline(never)]
    pub(crate) fn count_fastutil_order(
        &mut self,
        r: &MethodRef,
        receiver: Option<&Value>,
        args: &[Value],
    ) -> Result<Option<Value>, NativeError> {
        // The values before the names: most calls are given no such collection.
        let own = receiver.and_then(|value| Some((value, self.unordered_fastutil(value)?)));
        let given: Vec<(&Value, (Value, usize))> = args
            .iter()
            .filter_map(|value| Some((value, self.unordered_fastutil(value)?)))
            .collect();
        if own.is_none() && given.is_empty() {
            return Ok(None);
        }
        if picks_by_order(&r.name)
            && own.as_ref().is_some_and(|(_, own)| self.has_an_order(own))
            && !self.runs_jar_method(r, receiver)
        {
            return self.counted_unknown(r).map(Some);
        }
        let reads_receiver = r.name != "<init>" && !order_free_member(&r.name);
        // A lambda or method reference only hands its arguments on: the
        // target's call is looked at when it runs (`invoke_callback_body`).
        let handed_on = receiver.and_then(callback_marker::callback_text).is_some();
        // Filling an unordered collection: its own reads are counted.
        let fills_unordered = matches!(r.name.as_str(), "putAll" | "addAll")
            && receiver
                .and_then(|value| self.fastutil_class(value))
                .is_some_and(|class| unordered_class(&class));
        let reads_arguments = !keeps_argument(r) && !handed_on && !fills_unordered;
        // The classes and the method before the contents.
        let own_walked = own.as_ref().is_some_and(|(value, own)| {
            matches!(r.name.as_str(), "removeAll" | "retainAll")
                && self.has_an_order(own)
                && self.walk_is_observed(&r.name, None, value, 1)
        });
        let shown = own
            .as_ref()
            .filter(|_| reads_receiver)
            .map(|(_, own)| own)
            .into_iter()
            .chain(
                given
                    .iter()
                    .filter(|_| reads_arguments)
                    .map(|(_, given)| given),
            )
            .any(|collection| self.has_an_order(collection));
        // Else only the elements' own code may see the order.
        let walked = || {
            // A fill hashes a map's keys only.
            let fill = matches!(r.name.as_str(), "putAll" | "addAll" | "<init>");
            !reads_arguments
                && !handed_on
                && given.iter().any(|(value, given)| {
                    // A map itself, not a view of one, lists keys and values.
                    let step = if fill && **value == given.0 {
                        given.1
                    } else {
                        1
                    };
                    self.has_an_order(given)
                        && self.walks_argument(r, receiver, value)
                        && self.walk_is_observed(&r.name, receiver, value, step)
                })
        };
        if (shown || own_walked || walked()) && !self.runs_jar_method(r, receiver) {
            self.host.count_order_read(r)?;
        }
        Ok(None)
    }
}
