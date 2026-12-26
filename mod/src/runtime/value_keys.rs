//! Key lookups by value on the maps and sets that are no `HashMap`:
//! `ConcurrentHashMap` (and `Properties`), `Hashtable`, `WeakHashMap`,
//! `CopyOnWriteArraySet`, and `Collections.newSetFromMap` over them and over
//! a `HashMap`.
//!
//! The host finds a key by its marker, which for a record, a jar class with
//! its own `equals`, a `new UUID(..)`, a list or a `Map.entry` names the one
//! object: an equal key was silently not found. The members that look a key
//! up are answered here for such keys, with `hashCode` and `equals` run as
//! the JDK runs them (read off JDK 25 runs):
//!
//! - `ConcurrentHashMap` and `WeakHashMap` ask `key.equals(stored)`,
//!   `Hashtable` asks `stored.equals(key)` (even for the very same object),
//!   each only for a stored key of the same hash;
//! - `CopyOnWriteArraySet` calls no `hashCode` and asks
//!   `key.equals(element)` element by element;
//! - `WeakHashMap` inherits `Map`'s two-step `putIfAbsent`, `replace` and
//!   `remove(key, value)`, which look the key up twice;
//! - `ConcurrentHashMap.putIfAbsent`/`computeIfAbsent` ask a bin's first
//!   node twice.
//!
//! The stored hash is the one the key had when it was put, kept in a
//! [`HashTable`] used as an index only: the host's list, and so the order
//! these collections iterate in, is left as it was. Strings, boxes, enum
//! constants and objects that keep `Object`'s members never come here.
//!
//! Counted instead of answered: two stored keys of one hash whose `equals`
//! is jar code (which runs first depends on the bin), a key whose stored hash
//! is not known, and a bulk call whose `equals` order follows an iteration
//! order these collections do not have.

use super::*;
use hash_collections::{Lookup, TableKind};
use hash_table::HashTable;
use object_methods::{CollectionKind, Equality, identical};

/// How a collection that is no `HashMap` compares keys.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub(crate) enum KeyRule {
    /// `ConcurrentHashMap`, and `Properties`, which delegates to one.
    Concurrent,
    Hashtable,
    Weak,
    /// `CopyOnWriteArraySet`.
    Array,
}

/// Where a call's keys are.
#[derive(Clone, Debug)]
struct Target {
    /// The collection whose host list holds the keys.
    list: Value,
    marker: String,
    /// The list's shape: a map's (keys and values) or a set's.
    kind: TableKind,
    /// `None`: a set over a `HashMap`, whose own table answers.
    rule: Option<KeyRule>,
    /// The call is a set's (`add`, `contains`), whatever holds the keys.
    set: bool,
}

/// How deep a key's elements are looked through for jar code.
const MAX_KEY_DEPTH: usize = 4;

const TRUE: Value = Value::Boxed(Boxed::Boolean(true));

fn null_pointer(message: Option<&str>) -> NativeError {
    NativeError::UncaughtException {
        class: "java/lang/NullPointerException".into(),
        message: message.map(str::to_owned),
        frame: None,
    }
}

fn null_key_hash() -> NativeError {
    null_pointer(Some(
        "Cannot invoke \"Object.hashCode()\" because \"key\" is null",
    ))
}

/// The `NullPointerException` a `ConcurrentHashMap` or `Hashtable` member
/// throws for a `null` key or value.
fn rejected_null(rule: KeyRule, name: &str, args: &[Value]) -> Option<NativeError> {
    let null = |index: usize| args.get(index) == Some(&Value::Ref(None));
    let table = rule == KeyRule::Hashtable;
    let key = || {
        if table {
            null_key_hash()
        } else {
            null_pointer(None)
        }
    };
    match (name, args.len()) {
        ("get" | "containsKey", 1) | ("remove", 1) | ("getOrDefault", 2) => {
            null(0).then(null_key_hash)
        }
        ("containsValue" | "contains", 1) => null(0).then(|| null_pointer(None)),
        ("put" | "putIfAbsent" | "replace", 2) => {
            if null(1) {
                Some(null_pointer(None))
            } else {
                null(0).then(key)
            }
        }
        ("remove", 2) => match (null(0), null(1)) {
            (_, true) if table => Some(null_pointer(None)),
            (true, _) => Some(key()),
            _ => None,
        },
        ("replace", 3) => {
            if null(1) || null(2) {
                Some(null_pointer(None))
            } else {
                null(0).then(key)
            }
        }
        _ => None,
    }
}

impl<H: Host> Runtime<'_, H> {
    /// Whether an equal key of `value` may be another object with another
    /// marker, or its `hashCode`/`equals` are jar code a lookup runs. A
    /// `Path`, an identifier or an `Optional` of a string is one marker per
    /// value, which the host finds as before.
    fn value_key(&self, value: &Value) -> bool {
        match self.equality_of(value) {
            Equality::Null | Equality::Platform | Equality::Identity => false,
            Equality::Jar { .. } => true,
            Equality::Host => {
                if crate::runtime::host_jdk_value::uuid_bits_of(value).is_some()
                    || crate::runtime::host_jdk_value::is_uuid_object(value)
                    || self.host_collection_kind(value).is_some()
                    || object_methods::is_map_entry(value)
                    || self.jar_server_value_key(value).is_some()
                {
                    return true;
                }
                // An object the jar made of a JDK class (`BigDecimal`), unless
                // Java 25's class keeps `Object.equals`.
                crate::runtime::jar_object::object_key(value).is_some()
                    && self.jdk_base_class(value).is_none_or(|class| {
                        crate::runtime::jdk_object_methods::overrides(
                            &class,
                            crate::runtime::jdk_object_methods::Member::Equals,
                        ) != Some(false)
                    })
            }
        }
    }

    /// Whether an element of the set `set` is found by value.
    pub(crate) fn holds_value_keys(&self, set: &Value) -> bool {
        self.collection_elements(set)
            .is_ok_and(|elements| elements.iter().any(|element| self.value_key(element)))
    }

    /// Whether comparing `value` runs no jar code, so the order of the
    /// comparisons cannot be seen.
    fn silent_key(&self, value: &Value, depth: usize) -> bool {
        match self.equality_of(value) {
            Equality::Null | Equality::Platform | Equality::Identity => true,
            Equality::Jar { .. } => self.pure_equality(value),
            Equality::Host => {
                if self.pure_equality(value) || self.host_collection_kind(value).is_none() {
                    return true;
                }
                depth < MAX_KEY_DEPTH
                    && self.collection_elements(value).is_ok_and(|elements| {
                        elements
                            .iter()
                            .all(|element| self.silent_key(element, depth + 1))
                    })
            }
        }
    }

    fn all_silent(&self, values: &[Value]) -> bool {
        values.iter().all(|value| self.silent_key(value, 0))
    }

    /// The hash of a key that reached the collection by a path that did not
    /// ask for it, where asking now is unseen and cannot have changed.
    fn settled_hash(&mut self, value: &Value) -> Result<Option<i32>, NativeError> {
        let settled = match self.equality_of(value) {
            Equality::Null | Equality::Platform => true,
            Equality::Identity => false,
            Equality::Jar { .. } => self.pure_equality(value),
            Equality::Host => {
                crate::runtime::host_jdk_value::is_uuid_object(value)
                    || crate::runtime::host_jdk_value::uuid_bits_of(value).is_some()
                    || self.pure_equality(value)
                    || (self
                        .host_collection_class(value)
                        .is_some_and(|class| class.starts_with("java/util/ImmutableCollections$"))
                        && self.silent_key(value, 0)
                        && self.collection_elements(value).is_ok_and(|elements| {
                            elements.iter().all(|element| {
                                matches!(
                                    self.equality_of(element),
                                    Equality::Null | Equality::Platform
                                )
                            })
                        }))
            }
        };
        if settled {
            self.java_hash(value)
        } else {
            Ok(None)
        }
    }

    /// [`Self::table_lookup`] in the index of a collection that is no
    /// `HashMap`, for a key of hash `hash`.
    pub(crate) fn value_table_lookup(
        &mut self,
        table: &HashTable,
        rule: KeyRule,
        key: &Value,
        hash: i32,
        reading: bool,
    ) -> Result<Lookup, NativeError> {
        let candidates = table.candidates(hash);
        if candidates.len() > 1 && !(self.silent_key(key, 0) && self.all_silent(&candidates)) {
            return Ok(Lookup::Unknown);
        }
        let null = Value::Ref(None);
        for stored in candidates {
            // A `null` key (a `WeakHashMap`'s) is only ever itself.
            if *key == null || stored == null {
                if *key == stored {
                    return Ok(Lookup::Found(stored));
                }
                continue;
            }
            let found = if rule == KeyRule::Hashtable {
                self.java_equals(&stored, key)?
            } else {
                identical(&stored, key) || self.java_equals(key, &stored)?
            };
            if found {
                return Ok(Lookup::Found(stored));
            }
        }
        // Keys of unknown stored hash: unknown where one could be this key.
        for stored in table.unplaced.values().cloned().collect::<Vec<_>>() {
            if matches!(self.equality_of(&stored), Equality::Identity) {
                continue;
            }
            if !(self.silent_key(key, 0) && self.silent_key(&stored, 0))
                || self.objects_equals(key, &stored)?
            {
                return Ok(Lookup::Unknown);
            }
        }
        // The same object under another stored hash (mutated after it was
        // put): the JDK misses it, an insertion would need a second node for
        // one marker.
        if !reading && table.contains(&collection_item_marker(key)) {
            return Ok(Lookup::Unknown);
        }
        Ok(Lookup::Absent)
    }

    /// The collection the members of `value` look keys up in, when it is one
    /// this module answers for.
    fn value_target(&mut self, value: &Value) -> Option<Target> {
        let set = self.host.is_set_from_map(value);
        let list = if set {
            self.host.set_from_map_source(value)?
        } else {
            value.clone()
        };
        let marker = expect_ref(&list)?.clone();
        if let Some(kind) = self.hash_table_kind(&list) {
            // A `HashMap` or `HashSet` has its own path; a set over a map
            // uses the map's.
            return (set && kind.map).then_some(Target {
                list,
                marker,
                kind,
                rule: None,
                set,
            });
        }
        let rule = match self.host_collection_class(&list)?.as_str() {
            "java/util/concurrent/ConcurrentHashMap" | "java/util/Properties" => {
                KeyRule::Concurrent
            }
            "java/util/Hashtable" => KeyRule::Hashtable,
            "java/util/WeakHashMap" => KeyRule::Weak,
            "java/util/concurrent/CopyOnWriteArraySet" => KeyRule::Array,
            _ => return None,
        };
        if self.host.is_view_copy(&marker) || !self.host.has_mutable_collection(&marker) {
            return None;
        }
        let array = rule == KeyRule::Array;
        Some(Target {
            list,
            marker,
            kind: TableKind {
                map: !array,
                linked: true,
            },
            rule: Some(rule),
            set: set || array,
        })
    }

    /// The table of `target`, in step with its list.
    fn open_keys(&mut self, target: &Target) -> Result<HashTable, NativeError> {
        let Some(rule) = target.rule else {
            self.resync_hash_table(&target.list)?;
            return Ok(self.take_table(&target.marker, target.kind));
        };
        let old = self.host.take_hash_table(&target.marker);
        let generation = self.host.collection_generation(&target.marker);
        if let Some(table) = &old
            && table.foreign.is_some()
            && generation.is_some()
            && table.synced == generation
        {
            return Ok(old.unwrap_or_else(|| HashTable::new(None, 0.75)));
        }
        let mut table = HashTable::new(None, 0.75);
        table.linked = true;
        table.foreign = Some(rule);
        // `CopyOnWriteArraySet` keeps no hashes.
        if rule != KeyRule::Array {
            let entries = self.collection_elements(&target.list)?;
            for key in entries.iter().step_by(2) {
                let marker = collection_item_marker(key);
                let hash = match &old {
                    Some(old) if old.contains(&marker) => old.stored_hash(&marker),
                    _ => self.settled_hash(key)?,
                };
                table.insert(key, hash)?;
            }
        }
        table.synced = generation;
        Ok(table)
    }

    /// Where `key` is in a collection that is no `HashMap`, and the hash it
    /// was looked up by.
    fn value_find(
        &mut self,
        target: &Target,
        table: &HashTable,
        key: &Value,
        reading: bool,
    ) -> Result<(Lookup, Option<i32>), NativeError> {
        let rule = target.rule.unwrap_or(KeyRule::Concurrent);
        let marker = collection_item_marker(key);
        let jar = matches!(self.equality_of(key), Equality::Jar { .. });
        // The same marker is the same value (a `Path`, a game handle): no
        // jar code to run, unless the key can change under its marker.
        let same_marker = !jar && self.host_collection_kind(key).is_none();
        if rule == KeyRule::Array {
            let elements = self.collection_elements(&target.list)?;
            let null = Value::Ref(None);
            for stored in &elements {
                let found = if *key == null {
                    *stored == null
                } else {
                    self.java_equals(key, stored)?
                };
                if found {
                    return Ok((Lookup::Found(stored.clone()), None));
                }
            }
            let held = same_marker
                && elements
                    .iter()
                    .any(|stored| collection_item_marker(stored) == marker);
            return Ok(if held {
                (Lookup::Found(key.clone()), None)
            } else {
                (Lookup::Absent, None)
            });
        }
        if same_marker && table.contains(&marker) {
            return Ok((Lookup::Found(key.clone()), table.stored_hash(&marker)));
        }
        let hash = self.java_hash(key)?;
        // A key of identity hash is found by `==` alone.
        if hash.is_none()
            && rule != KeyRule::Hashtable
            && table.contains(&marker)
            && self.host_collection_kind(key).is_none()
        {
            return Ok((Lookup::Found(key.clone()), None));
        }
        let found = if reading {
            self.table_lookup_read(table, key, hash)?
        } else {
            self.table_lookup(table, key, hash)?
        };
        Ok((found, hash))
    }

    /// A lookup by `target`'s own members. `None` when unknown.
    fn target_find(
        &mut self,
        target: &Target,
        table: &HashTable,
        key: &Value,
    ) -> Result<Option<Option<Value>>, NativeError> {
        let found = if target.rule.is_none() {
            self.get_node(table, key)?
        } else {
            self.value_find(target, table, key, true)?.0
        };
        Ok(match found {
            Lookup::Found(stored) => Some(Some(stored)),
            Lookup::Absent => Some(None),
            Lookup::Unknown => None,
        })
    }

    /// Where the node `stored` starts in the host's list. An index keeps
    /// every key's position, so a large map is not searched per call.
    fn entry_position(
        &self,
        target: &Target,
        table: &mut HashTable,
        stored: &Value,
    ) -> Option<usize> {
        let step = if target.kind.map { 2 } else { 1 };
        let list = self.host.collection_slice(&target.marker)?;
        let marker = collection_item_marker(stored);
        if !matches!(target.rule, None | Some(KeyRule::Array)) {
            let positions = table.positions.get_or_insert_with(|| {
                list.iter()
                    .step_by(step)
                    .enumerate()
                    .map(|(index, key)| (collection_item_marker(key), index))
                    .collect()
            });
            return positions.get(&marker).map(|index| index * step);
        }
        list.iter()
            .step_by(step)
            .position(|key| key == stored || collection_item_marker(key) == marker)
            .map(|index| index * step)
    }

    fn entry_value(&self, target: &Target, table: &mut HashTable, stored: &Value) -> Value {
        self.entry_position(target, table, stored)
            .and_then(|at| self.host.collection_slice(&target.marker)?.get(at + 1))
            .cloned()
            .unwrap_or(Value::Ref(None))
    }

    fn set_entry_value(
        &mut self,
        target: &Target,
        table: &mut HashTable,
        stored: &Value,
        value: Value,
    ) {
        let Some(at) = self.entry_position(target, table, stored) else {
            return;
        };
        if let Some(list) = self.host.collection_vec_mut(&target.marker) {
            list[at + 1] = value;
        }
        self.keep_synced(&target.marker, table, true);
    }

    fn push_entry(
        &mut self,
        target: &Target,
        table: &mut HashTable,
        key: &Value,
        hash: Option<i32>,
        value: Option<Value>,
    ) -> Result<(), NativeError> {
        if target.rule != Some(KeyRule::Array) {
            table.insert(key, hash)?;
        }
        let step = 1 + usize::from(value.is_some());
        if let Some(list) = self.host.collection_vec_mut(&target.marker) {
            if let Some(positions) = &mut table.positions {
                positions.insert(collection_item_marker(key), list.len() / step);
            }
            list.push(key.clone());
            list.extend(value);
        }
        self.keep_synced(&target.marker, table, true);
        Ok(())
    }

    fn drop_entry(&mut self, target: &Target, table: &mut HashTable, stored: &Value) {
        let Some(at) = self.entry_position(target, table, stored) else {
            return;
        };
        let step = if target.kind.map { 2 } else { 1 };
        if let Some(list) = self.host.collection_vec_mut(&target.marker) {
            list.drain(at..at + step);
        }
        table.remove(&collection_item_marker(stored));
        table.positions = None;
        self.keep_synced(&target.marker, table, true);
    }

    /// `put`/`putIfAbsent`: the previous value. `None` when unknown.
    fn target_put(
        &mut self,
        target: &Target,
        table: &mut HashTable,
        key: &Value,
        value: Value,
        only_if_absent: bool,
    ) -> Result<Option<Value>, NativeError> {
        let Some(rule) = target.rule else {
            return self.put_value(&target.list, table, key, value, only_if_absent);
        };
        // `Map.putIfAbsent`, which `WeakHashMap` inherits: `get`, then `put`.
        let twice = only_if_absent && rule == KeyRule::Weak && !self.silent_key(key, 0);
        let (mut found, hash) = self.value_find(target, table, key, false)?;
        if twice {
            let absent = match &found {
                Lookup::Found(stored) => {
                    self.entry_value(target, table, stored) == Value::Ref(None)
                }
                _ => true,
            };
            if absent && found != Lookup::Unknown {
                found = self.value_find(target, table, key, false)?.0;
            }
        }
        match found {
            Lookup::Unknown => Ok(None),
            Lookup::Found(stored) => {
                let old = self.entry_value(target, table, &stored);
                if !only_if_absent || old == Value::Ref(None) {
                    self.set_entry_value(target, table, &stored, value);
                }
                Ok(Some(old))
            }
            Lookup::Absent => {
                if only_if_absent && !self.second_bin_walk(table, rule, key, hash)? {
                    return Ok(None);
                }
                self.push_entry(target, table, key, hash, Some(value))?;
                Ok(Some(Value::Ref(None)))
            }
        }
    }

    /// `ConcurrentHashMap.putVal` with `onlyIfAbsent`, and
    /// `computeIfAbsent`, look at a bin's first node before they lock it and
    /// walk it: an unequal first node of the same hash is asked twice. `false`
    /// where which node is first is not known.
    fn second_bin_walk(
        &mut self,
        table: &HashTable,
        rule: KeyRule,
        key: &Value,
        hash: Option<i32>,
    ) -> Result<bool, NativeError> {
        let Some(hash) = hash else {
            return Ok(true);
        };
        if rule != KeyRule::Concurrent || self.silent_key(key, 0) {
            return Ok(true);
        }
        let candidates = table.candidates(hash);
        let [first] = candidates.as_slice() else {
            return Ok(true);
        };
        if table.len() != 1 {
            return Ok(false);
        }
        self.java_equals(key, first)?;
        Ok(true)
    }

    /// A set's `add`. `None` when unknown.
    fn target_add(
        &mut self,
        target: &Target,
        table: &mut HashTable,
        element: &Value,
    ) -> Result<Option<bool>, NativeError> {
        if target.rule != Some(KeyRule::Array) {
            // `SetFromMap.add`: `m.put(e, Boolean.TRUE) == null`.
            let old = self.target_put(target, table, element, TRUE, false)?;
            return Ok(old.map(|old| old == Value::Ref(None)));
        }
        Ok(match self.value_find(target, table, element, false)?.0 {
            Lookup::Unknown => None,
            Lookup::Found(_) => Some(false),
            Lookup::Absent => {
                self.push_entry(target, table, element, None, None)?;
                Some(true)
            }
        })
    }

    /// `remove(key)`: the removed value (`None` inside when nothing was).
    /// `None` when unknown.
    fn target_remove(
        &mut self,
        target: &Target,
        table: &mut HashTable,
        key: &Value,
    ) -> Result<Option<Option<Value>>, NativeError> {
        if target.rule.is_none() {
            return self.remove_node(&target.list, target.kind, table, key, None);
        }
        // `WeakHashMap.keySet().remove` is `containsKey`, then `remove`.
        let twice = target.set && target.rule == Some(KeyRule::Weak) && !self.silent_key(key, 0);
        let mut found = self.value_find(target, table, key, true)?.0;
        if twice && matches!(found, Lookup::Found(_)) {
            found = self.value_find(target, table, key, true)?.0;
        }
        Ok(match found {
            Lookup::Unknown => None,
            Lookup::Absent => Some(None),
            Lookup::Found(stored) => {
                let value = if target.kind.map {
                    self.entry_value(target, table, &stored)
                } else {
                    TRUE
                };
                self.drop_entry(target, table, &stored);
                Some(Some(value))
            }
        })
    }

    /// Whether the value `wanted` a call names is the stored `current`, asked
    /// as `rule`'s `remove(k, v)` and `replace(k, v, w)` ask.
    fn value_matches(
        &mut self,
        rule: KeyRule,
        wanted: &Value,
        current: &Value,
    ) -> Result<bool, NativeError> {
        let null = Value::Ref(None);
        if *wanted == null || *current == null {
            return Ok(*wanted == *current);
        }
        Ok(match rule {
            KeyRule::Hashtable => self.java_equals(current, wanted)?,
            KeyRule::Weak => identical(current, wanted) || self.java_equals(current, wanted)?,
            KeyRule::Concurrent | KeyRule::Array => {
                identical(wanted, current) || self.java_equals(wanted, current)?
            }
        })
    }

    /// The members of a collection this module answers for, called with keys
    /// the host's markers cannot find. `None` leaves the call to the host,
    /// counted when its answer is not known.
    pub(crate) fn value_keyed_call(
        &mut self,
        r: &MethodRef,
        opcode: u8,
        receiver: Option<&Value>,
        args: &[Value],
    ) -> Result<Option<Value>, NativeError> {
        let Some(receiver) = receiver.filter(|_| matches!(opcode, 0xb6 | 0xb7 | 0xb9)) else {
            return Ok(None);
        };
        if r.name == "<init>" {
            return self.value_keyed_copy(r, receiver, args);
        }
        match r.name.as_str() {
            "putAll" | "addAll" | "containsAll" | "removeAll" | "retainAll" | "equals" => {}
            // A single key or value: nothing to do (and no collection to
            // look at) unless one is found by value or `null`.
            "get" | "getOrDefault" | "containsKey" | "containsValue" | "contains" | "put"
            | "putIfAbsent" | "replace" | "remove" | "add"
                if args
                    .iter()
                    .any(|value| *value == Value::Ref(None) || self.value_key(value)) => {}
            _ => return Ok(None),
        }
        if let Some(marker) = expect_ref(receiver).cloned()
            && self.host.is_view_copy(&marker)
        {
            return self.value_keyed_view(r, &marker, args);
        }
        let Some(target) = self.value_target(receiver) else {
            return Ok(None);
        };
        if self.collection_uncertain(receiver) || self.collection_uncertain(&target.list) {
            return Ok(None);
        }
        if !target.set
            && let Some(rule @ (KeyRule::Concurrent | KeyRule::Hashtable)) = target.rule
            && let Some(thrown) = rejected_null(rule, &r.name, args)
        {
            return Err(thrown);
        }
        if !self.call_needs_values(&target, &r.name, args)? {
            return Ok(None);
        }
        let mut table = self.open_keys(&target)?;
        let answer = if target.set {
            self.value_set_member(r, receiver, &target, &mut table, args)
        } else {
            self.value_map_member(r, receiver, &target, &mut table, args)
        };
        self.host.store_hash_table(&target.marker, table);
        answer
    }

    /// Whether any key (or value) the call compares needs more than a marker.
    fn call_needs_values(
        &mut self,
        target: &Target,
        name: &str,
        args: &[Value],
    ) -> Result<bool, NativeError> {
        let step = if target.kind.map { 2 } else { 1 };
        let any_of = |this: &Self, value: &Value, skip: usize, step: usize| {
            this.host_collection_kind(value).is_some()
                && this.collection_elements(value).is_ok_and(|elements| {
                    elements
                        .iter()
                        .skip(skip)
                        .step_by(step)
                        .any(|element| this.value_key(element))
                })
        };
        // The host has no `addAll`/`removeAll` for a set over a `HashMap`,
        // nor an `addAll` for a `CopyOnWriteArraySet`.
        if (target.rule.is_none() && matches!(name, "addAll" | "removeAll"))
            || (target.rule == Some(KeyRule::Array) && name == "addAll")
        {
            return Ok(true);
        }
        Ok(match (name, args) {
            ("putAll" | "addAll" | "containsAll" | "removeAll" | "retainAll", [source]) => {
                let source_step = if self.host_collection_kind(source) == Some(CollectionKind::Map)
                {
                    2
                } else {
                    1
                };
                any_of(self, source, 0, source_step) || any_of(self, &target.list, 0, step)
            }
            ("equals", [other]) => any_of(self, other, 0, 1) || any_of(self, &target.list, 0, 1),
            ("contains", [wanted]) if !target.set => self.value_key(wanted),
            ("remove" | "replace", [key, values @ ..]) if !values.is_empty() => {
                self.value_key(key) || values.iter().any(|value| self.value_key(value))
            }
            (_, [key, ..]) => self.value_key(key),
            _ => false,
        })
    }

    fn value_map_member(
        &mut self,
        r: &MethodRef,
        receiver: &Value,
        target: &Target,
        table: &mut HashTable,
        args: &[Value],
    ) -> Result<Option<Value>, NativeError> {
        let Some(rule) = target.rule else {
            return Ok(None);
        };
        let boolean = |flag: bool| Ok(Some(Value::Int(i32::from(flag))));
        let null = Value::Ref(None);
        match (r.name.as_str(), args) {
            ("get", [key]) | ("getOrDefault", [key, _]) => {
                match self.target_find(target, table, key)? {
                    Some(Some(stored)) => Ok(Some(self.entry_value(target, table, &stored))),
                    Some(None) => Ok(Some(args.get(1).cloned().unwrap_or(null))),
                    None => self.count_and_continue(r),
                }
            }
            ("containsKey", [key]) => match self.target_find(target, table, key)? {
                Some(found) => boolean(found.is_some()),
                None => self.count_and_continue(r),
            },
            (name @ ("put" | "putIfAbsent"), [key, value]) => {
                let only = name == "putIfAbsent";
                match self.target_put(target, table, key, value.clone(), only)? {
                    Some(old) => Ok(Some(old)),
                    None => self.count_and_continue(r),
                }
            }
            ("remove", [key]) => match self.target_remove(target, table, key)? {
                Some(removed) => Ok(Some(removed.unwrap_or(null))),
                None => self.count_and_continue(r),
            },
            ("remove", [key, value]) => match self.target_find(target, table, key)? {
                None => self.count_and_continue(r),
                Some(None) => boolean(false),
                Some(Some(stored)) => {
                    let current = self.entry_value(target, table, &stored);
                    let matches = self.value_matches(rule, value, &current)?;
                    if matches {
                        // `Map.remove(k, v)`: `remove(k)` looks again.
                        if rule == KeyRule::Weak && !self.silent_key(key, 0) {
                            self.target_find(target, table, key)?;
                        }
                        self.drop_entry(target, table, &stored);
                    }
                    boolean(matches)
                }
            },
            ("replace", [key, value]) => {
                let found = self.target_find(target, table, key)?;
                // `Map.replace`: `get`, then `put` (or `containsKey`).
                if rule == KeyRule::Weak && !self.silent_key(key, 0) && found.is_some() {
                    self.target_find(target, table, key)?;
                }
                match found {
                    None => self.count_and_continue(r),
                    Some(None) => Ok(Some(null)),
                    Some(Some(stored)) => {
                        let old = self.entry_value(target, table, &stored);
                        self.set_entry_value(target, table, &stored, value.clone());
                        Ok(Some(old))
                    }
                }
            }
            ("replace", [key, expected, value]) => match self.target_find(target, table, key)? {
                None => self.count_and_continue(r),
                Some(None) => boolean(false),
                Some(Some(stored)) => {
                    let current = self.entry_value(target, table, &stored);
                    let matches = self.value_matches(rule, expected, &current)?;
                    if matches {
                        if rule == KeyRule::Weak && !self.silent_key(key, 0) {
                            self.target_find(target, table, key)?;
                        }
                        self.set_entry_value(target, table, &stored, value.clone());
                    }
                    boolean(matches)
                }
            },
            ("containsValue" | "contains", [wanted]) => {
                let entries = self.collection_elements(&target.list)?;
                let values: Vec<Value> = entries.iter().skip(1).step_by(2).cloned().collect();
                if values.len() > 1 && !(self.silent_key(wanted, 0) && self.all_silent(&values)) {
                    return self.count_and_continue(r);
                }
                for current in &values {
                    // `WeakHashMap.containsValue` asks the wanted value.
                    let found = if rule == KeyRule::Weak {
                        self.value_matches(KeyRule::Concurrent, wanted, current)?
                    } else {
                        self.value_matches(rule, wanted, current)?
                    };
                    if found {
                        return boolean(true);
                    }
                }
                boolean(false)
            }
            ("putAll", [source]) => {
                if self.host_collection_kind(source) != Some(CollectionKind::Map) {
                    return Ok(None);
                }
                let entries = self.collection_elements(source)?;
                for pair in entries.chunks(2) {
                    let [key, value] = pair else { continue };
                    if rule != KeyRule::Weak
                        && (*key == null || *value == null)
                        && let Some(thrown) = rejected_null(rule, "put", pair)
                    {
                        return Err(thrown);
                    }
                    if self
                        .target_put(target, table, key, value.clone(), false)?
                        .is_none()
                    {
                        return self.count_and_continue(r);
                    }
                }
                Ok(Some(Value::Void))
            }
            ("equals", [other]) => self.value_map_equals(r, receiver, target, table, other),
            _ => Ok(None),
        }
    }

    /// `equals` of a `ConcurrentHashMap`, `Hashtable` or `WeakHashMap`.
    fn value_map_equals(
        &mut self,
        r: &MethodRef,
        receiver: &Value,
        target: &Target,
        table: &mut HashTable,
        other: &Value,
    ) -> Result<Option<Value>, NativeError> {
        let boolean = |flag: bool| Ok(Some(Value::Int(i32::from(flag))));
        if identical(receiver, other) {
            return boolean(true);
        }
        match self.host_collection_kind(other) {
            None => return Ok(None),
            Some(CollectionKind::Map) => {}
            Some(_) => return boolean(false),
        }
        let mine = self.collection_elements(&target.list)?;
        let theirs = self.collection_elements(other)?;
        if mine.len() != theirs.len() {
            return boolean(false);
        }
        let silent = self.all_silent(&mine) && self.all_silent(&theirs);
        // Which entry is compared first follows an unmodelled order.
        if !silent && mine.len() > 2 {
            return self.count_and_continue(r);
        }
        let null = Value::Ref(None);
        let concurrent = target.rule == Some(KeyRule::Concurrent);
        for pair in mine.chunks(2) {
            let [key, value] = pair else { continue };
            let Some((present, found)) = self.other_map_get(other, key)? else {
                return self.count_and_continue(r);
            };
            let equal = if *value == null {
                present && found == null
            } else if concurrent {
                found != null && (identical(&found, value) || self.java_equals(&found, value)?)
            } else {
                self.java_equals(value, &found)?
            };
            if !equal {
                return boolean(false);
            }
        }
        // `ConcurrentHashMap.equals` walks the other map too.
        if concurrent && !silent {
            for pair in theirs.chunks(2) {
                let [key, value] = pair else { continue };
                let Some(found) = self.target_find(target, table, key)? else {
                    return self.count_and_continue(r);
                };
                let Some(stored) = found else {
                    return boolean(false);
                };
                let current = self.entry_value(target, table, &stored);
                if !(identical(value, &current) || self.java_equals(value, &current)?) {
                    return boolean(false);
                }
            }
        }
        boolean(true)
    }

    /// `c.contains(element)` for the argument of a bulk call. `None` when
    /// unknown.
    fn source_contains(
        &mut self,
        source: &Value,
        element: &Value,
    ) -> Result<Option<bool>, NativeError> {
        if let Some(target) = self.value_target(source)
            && target.set
        {
            let table = self.open_keys(&target)?;
            let found = self.target_find(&target, &table, element);
            self.host.store_hash_table(&target.marker, table);
            return Ok(found?.map(|found| found.is_some()));
        }
        // `Set.of` finds an equal element by its hash: a scan answers the same
        // where no comparison can be seen.
        if *element != Value::Ref(None)
            && self.value_key(element)
            && self.host_collection_kind(source) == Some(CollectionKind::Set)
            && self
                .host_collection_class(source)
                .is_some_and(|class| class.starts_with("java/util/ImmutableCollections$"))
        {
            let held = self.collection_elements(source)?;
            if self.silent_key(element, 0) && self.all_silent(&held) {
                for item in &held {
                    if self.objects_equals(element, item)? {
                        return Ok(Some(true));
                    }
                }
                return Ok(Some(false));
            }
        }
        self.hash_aware_contains(source, element)
    }

    /// Whether `collection`'s keys are the ones `target` holds.
    fn shares_keys(&mut self, collection: &Value, target: &Target) -> bool {
        expect_ref(collection) == Some(&target.marker)
            || self
                .value_target(collection)
                .is_some_and(|other| other.marker == target.marker)
    }

    /// [`Self::source_contains`] for a set this module answers for.
    pub(crate) fn value_set_contains(
        &mut self,
        set: &Value,
        element: &Value,
    ) -> Option<Result<Option<bool>, NativeError>> {
        self.value_target(set)
            .filter(|target| target.set)
            .map(|_| self.source_contains(set, element))
    }

    /// `m.get(key)` on a map this module answers for: whether present, and
    /// the value. `Ok(None)` for another map.
    pub(crate) fn value_map_get(
        &mut self,
        map: &Value,
        key: &Value,
    ) -> Result<Option<Option<(bool, Value)>>, NativeError> {
        let Some(target) = self.value_target(map).filter(|target| !target.set) else {
            return Ok(None);
        };
        let mut table = self.open_keys(&target)?;
        let found = self.target_find(&target, &table, key);
        let answer = found.map(|found| {
            found.map(|found| match found {
                Some(stored) => (true, self.entry_value(&target, &mut table, &stored)),
                None => (false, Value::Ref(None)),
            })
        });
        self.host.store_hash_table(&target.marker, table);
        answer.map(Some)
    }

    fn value_set_member(
        &mut self,
        r: &MethodRef,
        receiver: &Value,
        target: &Target,
        table: &mut HashTable,
        args: &[Value],
    ) -> Result<Option<Value>, NativeError> {
        let boolean = |flag: bool| Ok(Some(Value::Int(i32::from(flag))));
        match (r.name.as_str(), args) {
            ("add", [element]) => match self.target_add(target, table, element)? {
                Some(added) => boolean(added),
                None => self.count_and_continue(r),
            },
            ("contains", [element]) => match self.target_find(target, table, element)? {
                Some(found) => boolean(found.is_some()),
                None => self.count_and_continue(r),
            },
            ("remove", [element]) => match self.target_remove(target, table, element)? {
                Some(removed) => boolean(removed.is_some()),
                None => self.count_and_continue(r),
            },
            ("addAll" | "containsAll" | "removeAll" | "retainAll", [source]) => {
                self.value_set_bulk(r, target, table, source)
            }
            ("equals", [other]) => self.value_set_equals(r, receiver, target, table, other),
            _ => Ok(None),
        }
    }

    fn value_set_bulk(
        &mut self,
        r: &MethodRef,
        target: &Target,
        table: &mut HashTable,
        source: &Value,
    ) -> Result<Option<Value>, NativeError> {
        let boolean = |flag: bool| Ok(Some(Value::Int(i32::from(flag))));
        let Some(kind) = self.host_collection_kind(source) else {
            return Ok(None);
        };
        if kind == CollectionKind::Map {
            return Ok(None);
        }
        let theirs = self.collection_elements(source)?;
        let step = if target.kind.map { 2 } else { 1 };
        let mine: Vec<Value> = self
            .collection_elements(&target.list)?
            .into_iter()
            .step_by(step)
            .collect();
        let silent = self.all_silent(&mine) && self.all_silent(&theirs);
        if !silent
            && theirs.len() > 1
            && (self.random_order(source) || self.identity_set_order_unknown(source))
        {
            return self.count_and_continue(r);
        }
        // A `ConcurrentHashMap` throws part-way through a `null` element.
        if target.rule == Some(KeyRule::Concurrent) && theirs.contains(&Value::Ref(None)) {
            return self.count_and_continue(r);
        }
        // The argument is this set (or another over the same map), whose
        // table is out: it holds each of its own elements.
        let itself = self.shares_keys(source, target);
        let mut changed = false;
        match r.name.as_str() {
            "addAll" => {
                for element in &theirs {
                    let Some(added) = self.target_add(target, table, element)? else {
                        return self.count_and_continue(r);
                    };
                    changed |= added;
                }
                boolean(changed)
            }
            "containsAll" => {
                for element in &theirs {
                    let Some(found) = self.target_find(target, table, element)? else {
                        return self.count_and_continue(r);
                    };
                    if found.is_none() {
                        return boolean(false);
                    }
                }
                boolean(true)
            }
            name => {
                let retain = name == "retainAll";
                // `ConcurrentHashMap`'s key set removes the argument's
                // elements; `AbstractSet` does when it is the larger side.
                let by_argument = !retain
                    && match target.rule {
                        Some(KeyRule::Concurrent) => true,
                        Some(KeyRule::Array) => false,
                        _ => mine.len() > theirs.len(),
                    };
                if by_argument {
                    for element in &theirs {
                        let Some(removed) = self.target_remove(target, table, element)? else {
                            return self.count_and_continue(r);
                        };
                        changed |= removed.is_some();
                    }
                    return boolean(changed);
                }
                // The set's own iteration order shows in the calls.
                let ordered = match target.rule {
                    Some(KeyRule::Array) => true,
                    None => !table.order_unknown(),
                    Some(_) => false,
                };
                if !silent && !ordered && mine.len() > 1 {
                    return self.count_and_continue(r);
                }
                for element in &mine {
                    let found = if itself {
                        Some(true)
                    } else {
                        self.source_contains(source, element)?
                    };
                    let Some(contained) = found else {
                        return self.count_and_continue(r);
                    };
                    if contained == retain {
                        continue;
                    }
                    // `it.remove()`: these two maps hash the key again.
                    if !silent && matches!(target.rule, Some(KeyRule::Concurrent | KeyRule::Weak)) {
                        self.java_hash(element)?;
                    }
                    self.drop_entry(target, table, element);
                    changed = true;
                }
                boolean(changed)
            }
        }
    }

    fn value_set_equals(
        &mut self,
        r: &MethodRef,
        receiver: &Value,
        target: &Target,
        table: &mut HashTable,
        other: &Value,
    ) -> Result<Option<Value>, NativeError> {
        let boolean = |flag: bool| Ok(Some(Value::Int(i32::from(flag))));
        if identical(receiver, other) {
            return boolean(true);
        }
        match self.host_collection_kind(other) {
            None => return Ok(None),
            Some(CollectionKind::Set) => {}
            Some(_) => return boolean(false),
        }
        let step = if target.kind.map { 2 } else { 1 };
        let mine: Vec<Value> = self
            .collection_elements(&target.list)?
            .into_iter()
            .step_by(step)
            .collect();
        let theirs = self.collection_elements(other)?;
        if mine.len() != theirs.len() {
            return boolean(false);
        }
        if self.shares_keys(other, target) {
            return boolean(true);
        }
        let silent = self.all_silent(&mine) && self.all_silent(&theirs);
        if !silent
            && theirs.len() > 1
            && (self.random_order(other) || self.identity_set_order_unknown(other))
        {
            return self.count_and_continue(r);
        }
        // `CopyOnWriteArraySet.equals` matches each element once.
        if target.rule == Some(KeyRule::Array) {
            let mut open: Vec<Value> = mine;
            for element in &theirs {
                let mut matched = None;
                for (index, held) in open.iter().enumerate() {
                    if self.java_equals(element, held)? {
                        matched = Some(index);
                        break;
                    }
                }
                let Some(index) = matched else {
                    return boolean(false);
                };
                open.remove(index);
            }
            return boolean(true);
        }
        // `ConcurrentHashMap`'s key set checks both ways round.
        let both = !silent && target.rule == Some(KeyRule::Concurrent);
        if both && mine.len() > 1 {
            return self.count_and_continue(r);
        }
        for element in &theirs {
            let Some(found) = self.target_find(target, table, element)? else {
                return self.count_and_continue(r);
            };
            if found.is_none() {
                return boolean(false);
            }
        }
        if both {
            for element in &mine {
                let Some(found) = self.source_contains(other, element)? else {
                    return self.count_and_continue(r);
                };
                if !found {
                    return boolean(false);
                }
            }
        }
        boolean(true)
    }

    /// `contains`/`containsAll` on a map's `keySet()` or `entrySet()`, which
    /// the host hands out as a copy: asked of the map.
    fn value_keyed_view(
        &mut self,
        r: &MethodRef,
        view: &str,
        args: &[Value],
    ) -> Result<Option<Value>, NativeError> {
        if !matches!(r.name.as_str(), "contains" | "containsAll") {
            return Ok(None);
        }
        let (Some(source), Some(kind), [wanted]) = (
            self.host.view_copy_source(view),
            self.host.view_copy_kind(view),
            args,
        ) else {
            return Ok(None);
        };
        if kind != "keySet" && kind != "entrySet" {
            return Ok(None);
        }
        let map = crate::runtime::jar_object::stored_value(&source);
        let Some(target) = self.value_target(&map).filter(|target| !target.set) else {
            return Ok(None);
        };
        if self.collection_uncertain(&map) {
            return Ok(None);
        }
        let wanted: Vec<Value> = if r.name == "contains" {
            vec![wanted.clone()]
        } else if self.host_collection_kind(wanted).is_some() {
            self.collection_elements(wanted)?
        } else {
            return Ok(None);
        };
        let mut pairs = Vec::with_capacity(wanted.len());
        for element in wanted {
            if kind == "keySet" {
                pairs.push((element, None));
            } else if element == Value::Ref(None) {
                return Ok(Some(Value::Int(0)));
            } else {
                let Some((key, value)) = self.host.map_entry_parts(&element) else {
                    return Ok(None);
                };
                pairs.push((key, Some(value)));
            }
        }
        let rule = target.rule.unwrap_or(KeyRule::Concurrent);
        if kind == "keySet"
            && rule != KeyRule::Weak
            && pairs.iter().any(|(key, _)| *key == Value::Ref(None))
        {
            return Err(null_key_hash());
        }
        if !pairs.iter().any(|(key, value)| {
            self.value_key(key) || value.as_ref().is_some_and(|value| self.value_key(value))
        }) {
            return Ok(None);
        }
        let mut table = self.open_keys(&target)?;
        let answer = self.view_holds(r, &target, &mut table, &pairs);
        self.host.store_hash_table(&target.marker, table);
        answer
    }

    fn view_holds(
        &mut self,
        r: &MethodRef,
        target: &Target,
        table: &mut HashTable,
        pairs: &[(Value, Option<Value>)],
    ) -> Result<Option<Value>, NativeError> {
        let rule = target.rule.unwrap_or(KeyRule::Concurrent);
        for (key, value) in pairs {
            let Some(found) = self.target_find(target, table, key)? else {
                return self.count_and_continue(r);
            };
            let Some(stored) = found else {
                return Ok(Some(Value::Int(0)));
            };
            let Some(value) = value else {
                continue;
            };
            // `WeakHashMap`'s entry set looks twice, then compares the node.
            if rule == KeyRule::Weak && !self.silent_key(key, 0) {
                self.target_find(target, table, key)?;
                self.java_equals(&stored, key)?;
            }
            let current = self.entry_value(target, table, &stored);
            if !self.value_matches(rule, value, &current)? {
                return Ok(Some(Value::Int(0)));
            }
        }
        Ok(Some(Value::Int(1)))
    }

    /// `new ConcurrentHashMap<>(map)` and its kind: the entries are put one
    /// by one, so the keys are hashed (and merged) as the JDK does.
    fn value_keyed_copy(
        &mut self,
        r: &MethodRef,
        receiver: &Value,
        args: &[Value],
    ) -> Result<Option<Value>, NativeError> {
        let array = r.owner == "java/util/concurrent/CopyOnWriteArraySet";
        let map = matches!(
            r.owner.as_str(),
            "java/util/concurrent/ConcurrentHashMap"
                | "java/util/Hashtable"
                | "java/util/WeakHashMap"
        );
        let [source] = args else {
            return Ok(None);
        };
        let fits = (map && r.descriptor == "(Ljava/util/Map;)V")
            || (array && r.descriptor == "(Ljava/util/Collection;)V");
        if !fits || self.host_collection_kind(source).is_none() || self.collection_uncertain(source)
        {
            return Ok(None);
        }
        let step = if map { 2 } else { 1 };
        if !self
            .collection_elements(source)?
            .iter()
            .step_by(step)
            .any(|key| self.value_key(key))
        {
            return Ok(None);
        }
        let empty = MethodRef {
            owner: r.owner.clone(),
            name: "<init>".into(),
            descriptor: "()V".into(),
        };
        self.host.invoke_instance(&empty, receiver, &[])?;
        let Some(target) = self.value_target(receiver) else {
            return Ok(None);
        };
        let mut table = self.open_keys(&target)?;
        let add = MethodRef {
            owner: r.owner.clone(),
            name: if map { "putAll" } else { "addAll" }.into(),
            descriptor: r.descriptor.clone(),
        };
        let answer = if map {
            self.value_map_member(&add, receiver, &target, &mut table, args)
        } else {
            self.value_set_member(&add, receiver, &target, &mut table, args)
        };
        self.host.store_hash_table(&target.marker, table);
        answer.map(|_| Some(Value::Void))
    }

    /// The `compute*`/`merge` lookup of a key this module answers for: the
    /// entry's index among the map's pairs, and the key's hash.
    pub(crate) fn value_compute_lookup(
        &mut self,
        map: &Value,
        key: &Value,
        absent_only: bool,
    ) -> Result<Option<Option<(Option<usize>, Option<i32>)>>, NativeError> {
        if !self.value_key(key) {
            return Ok(None);
        }
        let Some(target) = self.value_target(map).filter(|target| !target.set) else {
            return Ok(None);
        };
        let mut table = self.open_keys(&target)?;
        let found = self.value_find(&target, &table, key, false);
        let answer = match found {
            Ok((Lookup::Found(stored), hash)) => Ok(Some(
                self.entry_position(&target, &mut table, &stored)
                    .map(|at| (Some(at / 2), hash)),
            )),
            Ok((Lookup::Absent, hash)) => {
                let known = match target.rule {
                    Some(rule) if absent_only => self.second_bin_walk(&table, rule, key, hash),
                    _ => Ok(true),
                };
                known.map(|known| Some(known.then_some((None, hash))))
            }
            Ok((Lookup::Unknown, _)) => Ok(Some(None)),
            Err(error) => Err(error),
        };
        self.host.store_hash_table(&target.marker, table);
        answer
    }

    /// `compute*`/`merge` added `key`, whose hash was `hash`, to `map`.
    pub(crate) fn value_compute_inserted(
        &mut self,
        map: &Value,
        key: &Value,
        hash: Option<i32>,
    ) -> Result<(), NativeError> {
        let Some(target) = self.value_target(map).filter(|target| !target.set) else {
            return Ok(());
        };
        let mut table = self
            .host
            .take_hash_table(&target.marker)
            .unwrap_or_else(|| {
                let mut table = HashTable::new(None, 0.75);
                table.linked = true;
                table.foreign = target.rule;
                table
            });
        let marker = collection_item_marker(key);
        table.remove(&marker);
        let result = table.insert(key, hash);
        // The next call reconciles the rest with the list.
        table.synced = None;
        self.host.store_hash_table(&target.marker, table);
        result
    }
}
