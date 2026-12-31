//! `equals` of a fastutil collection or map, by its contents.
//!
//! A fastutil collection equals any `java.util` or fastutil one of its kind
//! that holds the same elements, so wherever a collection compares it as an
//! element or a key (`ArrayList.contains`, `HashMap.get`) it is found by value
//! (`value_keys.rs`), not by its marker.

use std::collections::HashMap;
use std::hash::{DefaultHasher, Hash, Hasher};

use crate::runtime::fastutil_order::{Reading, receiver_reading};
use crate::runtime::object_methods::{CollectionKind, EQUALS, Equality};
use crate::runtime::{Boxed, MethodRef, NativeError, Runtime, Value, expect_ref, value_marker};

/// The hash of a number, a text or `null` that two equal values share; `None`
/// for a value only its `equals` can tell. Coarser than `equals`: it only
/// rules candidates out.
fn number_print(value: &Value) -> Option<u64> {
    let number = match value {
        Value::Int(int) => f64::from(*int),
        Value::Long(long) => *long as f64,
        Value::Float(float) => *float,
        Value::Boxed(boxed) => match *boxed {
            Boxed::Boolean(flag) => f64::from(u8::from(flag)),
            Boxed::Byte(byte) => f64::from(byte),
            Boxed::Short(short) => f64::from(short),
            Boxed::Character(unit) => f64::from(unit),
            Boxed::Integer(int) => f64::from(int),
            Boxed::Float(bits) => f64::from(f32::from_bits(bits)),
        },
        _ => return None,
    };
    // One `NaN`, and one zero: a fastutil primitive list compares by `==`.
    Some(if number.is_nan() {
        f64::NAN.to_bits()
    } else if number == 0.0 {
        0
    } else {
        number.to_bits()
    })
}

impl<H: crate::runtime::Host> Runtime<'_, H> {
    /// Whether `value` is a fastutil collection or map that compares its keys
    /// and elements (`values`: a map's values) by `==`: `ReferenceOpenHashSet`
    /// and `Reference2ObjectMap` their keys, `Object2ReferenceMap` its values.
    pub(crate) fn fastutil_by_reference(&self, value: &Value, values: bool) -> bool {
        self.fastutil_class(value).is_some_and(|class| {
            let name = class.rsplit('/').next().unwrap_or(&class);
            if values {
                name.contains("2Reference")
            } else {
                name.starts_with("Reference")
            }
        })
    }

    /// A hash that equal collections of `kind` share, read in place: of the
    /// elements (a map's keys). `None` where one may equal a value with another
    /// hash, so only `equals` tells.
    fn content_print(&self, value: &Value, kind: CollectionKind) -> Option<u64> {
        let step = if kind == CollectionKind::Map { 2 } else { 1 };
        let (mut print, mut at, mut opaque) = (0_u64, 0_usize, false);
        self.host.collection_any(value, &mut |element| {
            at += 1;
            if (at - 1) % step != 0 {
                return false;
            }
            let mut hasher = DefaultHasher::new();
            match element {
                Value::Ref(None) => {}
                Value::Ref(Some(text)) if self.marker_exact(element) => text.hash(&mut hasher),
                _ => match number_print(element) {
                    Some(number) => number.hash(&mut hasher),
                    None => opaque = true,
                },
            }
            let element = hasher.finish();
            print = if kind == CollectionKind::List {
                print.wrapping_mul(31).wrapping_add(element)
            } else {
                print.wrapping_add(element)
            };
            opaque
        })?;
        (!opaque).then_some(print.wrapping_mul(31).wrapping_add(at as u64))
    }

    /// The package of the primitive list behind `value` when it compares its
    /// elements to another of them by `==`, where `equals` of the boxes
    /// differs: a `double` or `float` one.
    fn floating_list(&self, value: &Value) -> Option<&'static str> {
        let root = self.mod_count_root(expect_ref(value)?);
        let class = self.fastutil_class(&crate::runtime::jar_object::stored_value(&root))?;
        ["/doubles/", "/floats/"]
            .into_iter()
            .find(|package| class.contains(package))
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
        // A `BigList` is no `java.util.List`: it equals only another.
        let big = |value: &Value| {
            self.fastutil_class(value)
                .is_some_and(|class| class.ends_with("BigList"))
        };
        match self.content_kind(b) {
            Some(theirs) if theirs == kind && big(a) == big(b) => {}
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
        let by_reference = [a, b].into_iter().any(|value| {
            self.fastutil_by_reference(value, false) || self.fastutil_by_reference(value, true)
        });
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
            let floating = self.floating_list(a);
            let primitive = floating.is_some() && floating == self.floating_list(b);
            for (left, right) in mine.iter().zip(&theirs) {
                let equal = match (left, right) {
                    (Value::Float(left), Value::Float(right)) if primitive => left == right,
                    _ => self.objects_equals(left, right)?,
                };
                if !equal {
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
        // Mine by `content_print`, made when a key is not found by its marker.
        let mut prints: Option<HashMap<Option<u64>, Vec<usize>>> = None;
        for row in theirs.chunks(step) {
            let mut found = index.get(&value_marker(&row[0])).copied();
            if found.is_none() && !self.marker_exact(&row[0]) {
                let prints = prints.get_or_insert_with(|| {
                    let mut prints: HashMap<_, Vec<usize>> = HashMap::new();
                    for at in (0..mine.len()).step_by(step) {
                        let print = self
                            .content_kind(&mine[at])
                            .and_then(|kind| self.content_print(&mine[at], kind));
                        prints.entry(print).or_default().push(at);
                    }
                    prints
                });
                let print = self
                    .content_kind(&row[0])
                    .and_then(|kind| self.content_print(&row[0], kind));
                let candidates: Vec<usize> = match print {
                    Some(print) => [Some(print), None]
                        .iter()
                        .filter_map(|print| prints.get(print))
                        .flatten()
                        .copied()
                        .collect(),
                    None => (0..mine.len()).step_by(step).collect(),
                };
                for at in candidates {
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
        let name = r.name.as_str();
        // Whether the member is given a collection of what it looks for.
        let bulk = matches!(
            name,
            "containsAll" | "removeAll" | "retainAll" | "addAll" | "putAll"
        );
        // The rest by the table of what each member reads, fastutil's
        // primitive forms (`getInt`, `removeBoolean`, `addTo`) included.
        if !bulk
            && !matches!(name, "containsValue" | "indexOf" | "lastIndexOf")
            && receiver_reading(name, false) != Reading::Key
        {
            return Ok(());
        }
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
        // A map's keys, or its values.
        let (skip, step) = match owner {
            "map" => {
                let values = name == "containsValue" || self.is_view(receiver, "values");
                (usize::from(values), 2)
            }
            _ => (0, 1),
        };
        // A list appends without looking.
        if owner == "list" && matches!(name, "add" | "addAll")
            || self.fastutil_by_reference(&root, skip == 1)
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
        // The host finds the needle itself by its marker, which is Java's
        // answer where keys are unique or the member only asks whether one is
        // there. A list's `indexOf` and `remove` mean the first equal element,
        // `lastIndexOf` the last, `removeAll` every one.
        let unique = step == 1 && owner != "list" || step == 2 && skip == 0;
        let every = !unique && matches!(name, "removeAll" | "retainAll");
        let backwards = name == "lastIndexOf";
        let asks = unique || name.starts_with("contains");
        for needle in &needles {
            let Some(kind) = self.content_kind(needle) else {
                continue;
            };
            let fastutil = self.fastutil_collection_kind(needle).is_some();
            let len = self.host.collection_len(needle);
            // Found by marker first, comparing nothing else.
            let mut at = 0_usize;
            if asks
                && self.host.collection_any(&root, &mut |element| {
                    at += 1;
                    (at - 1) % step == skip && element == needle
                }) == Some(true)
            {
                continue;
            }
            let print = self.content_print(needle, kind);
            // The elements that may equal it, without copying the rest.
            let (mut at, mut others) = (0_usize, Vec::new());
            self.host.collection_any(&root, &mut |element| {
                at += 1;
                if (at - 1) % step != skip {
                    return false;
                }
                if element == needle {
                    if backwards {
                        others.clear();
                    }
                    return !backwards && !every;
                }
                let theirs = self.host.collection_len(element);
                if (theirs.is_none() || theirs == len)
                    && print
                        .zip(self.content_print(element, kind))
                        .is_none_or(|(mine, theirs)| mine == theirs)
                {
                    others.push(element.clone());
                }
                false
            });
            for element in &others {
                if (fastutil || self.fastutil_collection_kind(element).is_some())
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
