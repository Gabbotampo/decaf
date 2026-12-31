//! `equals` of a fastutil collection or map, by its contents.
//!
//! A fastutil collection equals any `java.util` or fastutil one of its kind
//! that holds the same elements, so wherever a collection compares it as an
//! element or a key (`ArrayList.contains`, `HashMap.get`) it is found by value
//! (`value_keys.rs`), not by its marker.

use std::collections::HashMap;

use crate::runtime::object_methods::{CollectionKind, EQUALS, Equality};
use crate::runtime::{MethodRef, NativeError, Runtime, Value, value_marker};

impl<H: crate::runtime::Host> Runtime<'_, H> {
    /// Whether `value` is a fastutil collection that compares its elements,
    /// keys or values by `==` (`ReferenceOpenHashSet`, `Object2ReferenceMap`).
    pub(crate) fn fastutil_by_reference(&self, value: &Value) -> bool {
        self.fastutil_class(value)
            .is_some_and(|class| class.contains("Reference"))
    }

    /// `a.equals(b)` where either is a fastutil collection or map and `a` runs
    /// no jar `equals`; `None` elsewhere. One the contents do not decide
    /// without running jar code or a comparator is counted.
    pub(crate) fn fastutil_contents_equals(
        &mut self,
        a: &Value,
        b: &Value,
    ) -> Result<Option<bool>, NativeError> {
        if a == b
            || self.fastutil_collection_kind(a).is_none()
                && self.fastutil_collection_kind(b).is_none()
            || !matches!(self.equality_of(a), Equality::Host)
        {
            return Ok(None);
        }
        let Some(kind) = self.content_kind(a) else {
            return Ok(None);
        };
        let interface = match kind {
            CollectionKind::List => "java/util/List",
            CollectionKind::Set => "java/util/Set",
            CollectionKind::Map => "java/util/Map",
        };
        match self.content_kind(b) {
            Some(theirs) if theirs == kind => {}
            Some(_) => return Ok(Some(false)),
            None if *b == Value::Ref(None)
                || self.known_instance_of(b, interface) == Some(false) =>
            {
                return Ok(Some(false));
            }
            None => return self.counted_equals().map(Some),
        }
        // A collection built by a constructor the host does not model has no
        // elements to read.
        let (Ok(mine), Ok(theirs)) = (self.collection_elements(a), self.collection_elements(b))
        else {
            return self.counted_equals().map(Some);
        };
        // Sets and maps compare sizes first, running nothing when they differ.
        if kind != CollectionKind::List && mine.len() != theirs.len() {
            return Ok(Some(false));
        }
        let by_reference = self.fastutil_by_reference(a) || self.fastutil_by_reference(b);
        if self.sorted_lookup(a)
            || self.sorted_lookup(b)
            || !mine
                .iter()
                .chain(&theirs)
                .all(|value| self.silent_key(value, 0))
            || by_reference
                && mine
                    .iter()
                    .chain(&theirs)
                    .any(|value| !self.marker_exact(value))
        {
            return self.counted_equals().map(Some);
        }
        if kind == CollectionKind::List {
            if mine.len() != theirs.len() {
                return Ok(Some(false));
            }
            for (left, right) in mine.iter().zip(&theirs) {
                if !self.objects_equals(left, right)? {
                    return Ok(Some(false));
                }
            }
            return Ok(Some(true));
        }
        let step = if kind == CollectionKind::Map { 2 } else { 1 };
        let index: HashMap<_, usize> = mine
            .iter()
            .enumerate()
            .step_by(step)
            .map(|(at, key)| (value_marker(key), at))
            .collect();
        for row in theirs.chunks(step) {
            let mut found = index.get(&value_marker(&row[0])).copied();
            if found.is_none() && !self.marker_exact(&row[0]) {
                for at in (0..mine.len()).step_by(step) {
                    if self.objects_equals(&row[0], &mine[at])? {
                        found = Some(at);
                        break;
                    }
                }
            }
            let Some(at) = found else {
                return Ok(Some(false));
            };
            if step == 2 && !self.objects_equals(&mine[at + 1], &row[1])? {
                return Ok(Some(false));
            }
        }
        Ok(Some(true))
    }

    /// Count a lookup in a fastutil collection that finds by `equals` where an
    /// equal collection with another marker is there and either is fastutil:
    /// the host's copy finds by marker.
    pub(crate) fn count_fastutil_lookup(
        &mut self,
        r: &MethodRef,
        receiver: Option<&Value>,
        args: &[Value],
    ) -> Result<(), NativeError> {
        // Whether the member is given a collection of what it looks for, and
        // whether it looks among a map's values.
        let (bulk, values) = match r.name.as_str() {
            "containsValue" => (false, true),
            "get" | "getOrDefault" | "containsKey" | "contains" | "put" | "putIfAbsent" | "add"
            | "remove" | "rem" | "replace" | "indexOf" | "lastIndexOf" | "merge" | "compute"
            | "computeIfAbsent" | "computeIfPresent" => (false, false),
            "containsAll" | "removeAll" | "retainAll" | "addAll" | "putAll" => (true, false),
            _ => return Ok(()),
        };
        let (Some(receiver), Some(given)) = (receiver, args.first()) else {
            return Ok(());
        };
        if self.content_kind(given).is_none() {
            return Ok(());
        }
        let root = self.viewed_collection(receiver);
        let Some(owner) = self.fastutil_collection_kind(&root) else {
            return Ok(());
        };
        // A list appends without looking.
        if owner == "list" && matches!(r.name.as_str(), "add" | "addAll")
            || self.fastutil_by_reference(&root)
        {
            return Ok(());
        }
        let needles = if bulk {
            let Ok(mut held) = self.collection_elements(given) else {
                return Ok(());
            };
            if self.content_kind(given) == Some(CollectionKind::Map) {
                held = held.into_iter().step_by(2).collect();
            }
            held
        } else {
            vec![given.clone()]
        };
        if needles
            .iter()
            .all(|needle| self.content_kind(needle).is_none())
        {
            return Ok(());
        }
        let Ok(held) = self.collection_elements(&root) else {
            return Ok(());
        };
        // A map's keys, or its values.
        let (skip, step) = match owner {
            "map" => (usize::from(values || self.is_view(receiver, "values")), 2),
            _ => (0, 1),
        };
        for needle in &needles {
            let Some(kind) = self.content_kind(needle) else {
                continue;
            };
            let fastutil = self.fastutil_collection_kind(needle).is_some();
            for element in held.iter().skip(skip).step_by(step) {
                if element != needle
                    && (fastutil || self.fastutil_collection_kind(element).is_some())
                    && self.content_kind(element) == Some(kind)
                    && self.java_equals(needle, element)?
                {
                    return self.host.unknown_operand_call(r).map(drop);
                }
            }
        }
        Ok(())
    }

    fn counted_equals(&mut self) -> Result<bool, NativeError> {
        self.host.unknown_operand_call(&MethodRef {
            owner: "java/lang/Object".into(),
            name: "equals".into(),
            descriptor: EQUALS.into(),
        })?;
        Ok(false)
    }
}
