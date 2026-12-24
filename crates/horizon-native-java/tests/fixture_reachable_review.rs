//! Reachability and late-view observations, including Java 25 sequenced interfaces.
#[path = "support/javac_fixture.rs"]
mod javac_fixture;
use horizon_native_java::{Host, NativeError, StdHost};
const PROBE: &str = include_str!("fixtures/reachable_review/Probe.java");
const MUTATOR: &str = include_str!("fixtures/reachable_review/Mutator.java");
const METADATA: &str = include_str!("fixtures/reachable_review/ModMetadata.java");
const ORACLE: &str = include_str!("fixtures/reachable_review/java25.txt");
const VIEWS_ORACLE: &str = include_str!("fixtures/reachable_review/views.txt");
#[test]
fn escaped_and_derived_collections_count_every_later_read() {
    let fixture = javac_fixture::Fixture::build(
        "reachable-review",
        &[
            ("demo/Probe.java", PROBE),
            ("lib/Mutator.java", MUTATOR),
            (
                "net/fabricmc/loader/api/metadata/ModMetadata.java",
                METADATA,
            ),
        ],
    );
    let mut failures = Vec::new();
    for line in ORACLE.lines() {
        let (name, java) = line.split_once('=').unwrap();
        let mut host = fixture.jar.seed_host(StdHost::new());
        let answer = fixture.jar.invoke_method_with_args(
            "demo/Probe",
            name,
            "()Ljava/lang/String;",
            None,
            &[],
            &mut host,
        );
        let calls = host.unknown_host_calls();
        let read = if name == "opaqueResultText" {
            "#toString("
        } else if name == "opaqueResultString" {
            "#valueOf("
        } else if name == "streamView" {
            "#count("
        } else if name == "entryValue" {
            "#getValue("
        } else {
            "#size("
        };
        let count: usize = calls
            .iter()
            .filter(|(call, _)| call.contains(read))
            .map(|(_, n)| n)
            .sum();
        eprintln!(
            "{name}: Java={java}, Decaf={answer:?}, later_read_counts={count}, calls={calls:?}"
        );
        // #705 refuses the first dereference of a counted reference result.
        let refusal = match name {
            "entryView" => Some(("java/util/TreeMap", "entrySet", "()Ljava/util/Set;")),
            "keyView" => Some(("java/util/TreeMap", "keySet", "()Ljava/util/Set;")),
            "valuesView" => Some(("java/util/TreeMap", "values", "()Ljava/util/Collection;")),
            "streamView" => Some(("java/util/TreeMap", "values", "()Ljava/util/Collection;")),
            "entryValue" => Some(("java/util/TreeMap", "entrySet", "()Ljava/util/Set;")),
            "reversedView" => Some(("java/util/ArrayList", "reversed", "()Ljava/util/List;")),
            "subListView" => Some(("java/util/ArrayList", "subList", "(II)Ljava/util/List;")),
            "headView" => Some((
                "java/util/TreeMap",
                "headMap",
                "(Ljava/lang/Object;)Ljava/util/SortedMap;",
            )),
            "tailView" => Some((
                "java/util/TreeMap",
                "tailMap",
                "(Ljava/lang/Object;)Ljava/util/SortedMap;",
            )),
            "subMapView" => Some((
                "java/util/TreeMap",
                "subMap",
                "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/util/SortedMap;",
            )),
            "descendingView" => Some((
                "java/util/TreeMap",
                "descendingMap",
                "()Ljava/util/NavigableMap;",
            )),
            "navigableKeys" => Some((
                "java/util/TreeMap",
                "navigableKeySet",
                "()Ljava/util/NavigableSet;",
            )),
            "descendingKeys" => Some((
                "java/util/TreeMap",
                "descendingKeySet",
                "()Ljava/util/NavigableSet;",
            )),
            "sequencedListView" => Some((
                "java/util/SequencedCollection",
                "reversed",
                "()Ljava/util/SequencedCollection;",
            )),
            "sequencedSetView" => Some((
                "java/util/SequencedSet",
                "reversed",
                "()Ljava/util/SequencedSet;",
            )),
            "sequencedMapView" => Some((
                "java/util/SequencedMap",
                "reversed",
                "()Ljava/util/SequencedMap;",
            )),
            "sequencedKeyView" => Some((
                "java/util/SequencedMap",
                "sequencedKeySet",
                "()Ljava/util/SequencedSet;",
            )),
            "sequencedValuesView" => Some((
                "java/util/SequencedMap",
                "sequencedValues",
                "()Ljava/util/SequencedCollection;",
            )),
            "sequencedEntryView" => Some((
                "java/util/SequencedMap",
                "sequencedEntrySet",
                "()Ljava/util/SequencedSet;",
            )),
            "unmodifiableSequencedList" => Some((
                "java/util/Collections",
                "unmodifiableSequencedCollection",
                "(Ljava/util/SequencedCollection;)Ljava/util/SequencedCollection;",
            )),
            "unmodifiableSequencedSet" => Some((
                "java/util/Collections",
                "unmodifiableSequencedSet",
                "(Ljava/util/SequencedSet;)Ljava/util/SequencedSet;",
            )),
            "unmodifiableSequencedMap" => Some((
                "java/util/Collections",
                "unmodifiableSequencedMap",
                "(Ljava/util/SequencedMap;)Ljava/util/SequencedMap;",
            )),
            "opaqueResultView" => Some(("lib/Mutator", "collection", "()Ljava/util/List;")),
            "opaqueResultText" => Some(("lib/Mutator", "collection", "()Ljava/util/List;")),
            _ => None,
        };
        if let Some((owner, member, descriptor)) = refusal {
            assert!(
                matches!(&answer, Err(NativeError::UnknownValueUsed { call })
                if call.owner == owner && call.name == member && call.descriptor == descriptor),
                "{name}: expected refusal at {owner}#{member}{descriptor}: {answer:?}"
            );
            assert_eq!(count, 0, "{name}: refusal must precede the later read");
            let origin = format!("{owner}#{member}{descriptor}");
            assert_eq!(
                calls
                    .iter()
                    .filter(|(call, _)| call == &origin)
                    .map(|(_, n)| n)
                    .sum::<usize>(),
                1,
                "{name}: the refused producer must count exactly once"
            );
        } else if answer.is_err() || count != 1 {
            failures.push(name);
        }
    }
    assert!(
        failures.is_empty(),
        "uncounted or failed reads: {failures:?}"
    );
}
/// #705 refuses the first use of a view a counted call returns, so the
/// `*View` rows above stop at the producer. These rows keep the taint itself
/// tested without touching a placeholder: the view exists before the opaque
/// call (`early*`), or it is what the opaque call is handed and the backing
/// collection is read after (`via*`). Each later read is pinned to its exact
/// member and must count once, beside the one opaque `lib/Mutator` call.
/// Two reads return a reference the row then uses (`getValue`, `next`), so
/// #705 refuses at that very read, which still proves it counted.
#[test]
fn views_made_early_or_passed_in_count_the_backing_reads() {
    let fixture = javac_fixture::Fixture::build(
        "reachable-review-views",
        &[
            ("demo/Probe.java", PROBE),
            ("lib/Mutator.java", MUTATOR),
            (
                "net/fabricmc/loader/api/metadata/ModMetadata.java",
                METADATA,
            ),
        ],
    );
    const TREE_SIZE: &str = "java/util/TreeMap#size()I";
    const LIST_SIZE: &str = "java/util/ArrayList#size()I";
    const CONTAINS: &str = "java/util/List#contains(Ljava/lang/Object;)Z";
    const ADD: &str = "lib/Mutator#add(Ljava/util/Map;)V";
    const SET: &str = "lib/Mutator#clearAndSet(Ljava/util/List;)V";
    const CLEAR: &str = "lib/Mutator#clearColl(Ljava/util/Collection;)V";
    const CLEAR_MAP: &str = "lib/Mutator#clearMap(Ljava/util/Map;)V";
    // (row, the later read, the opaque call, refused at that read)
    let rows: &[(&str, &str, &str, bool)] = &[
        ("earlyEntrySet", "java/util/Set#size()I", ADD, false),
        ("earlyKeySet", "java/util/Set#size()I", ADD, false),
        ("earlyValues", "java/util/Collection#size()I", ADD, false),
        (
            "earlyStream",
            "java/util/stream/Stream#count()J",
            ADD,
            false,
        ),
        (
            "earlyEntry",
            "java/util/Map$Entry#getValue()Ljava/lang/Object;",
            "lib/Mutator#put(Ljava/util/Map;)V",
            true,
        ),
        ("earlyReversed", CONTAINS, SET, false),
        ("earlySubList", CONTAINS, SET, false),
        (
            "earlyIterator",
            "java/util/Iterator#next()Ljava/lang/Object;",
            SET,
            true,
        ),
        ("earlyUnmodMap", "java/util/Map#size()I", ADD, false),
        ("earlySyncMap", "java/util/Map#size()I", ADD, false),
        ("viaKeySet", TREE_SIZE, CLEAR, false),
        ("viaValues", TREE_SIZE, CLEAR, false),
        ("viaEntrySet", TREE_SIZE, CLEAR, false),
        ("viaReversed", LIST_SIZE, CLEAR, false),
        ("viaHeadMap", TREE_SIZE, CLEAR_MAP, false),
        ("viaDescMap", TREE_SIZE, CLEAR_MAP, false),
        ("viaSeqKeys", TREE_SIZE, CLEAR, false),
        (
            "viaIterator",
            LIST_SIZE,
            "lib/Mutator#drain(Ljava/util/Iterator;)V",
            false,
        ),
        ("viaSyncList", LIST_SIZE, CLEAR, false),
        ("viaCheckedList", LIST_SIZE, CLEAR, false),
        // #603 F1: only the `subList` edge was missed, because the opaque call
        // was counted inside `mod_count_before`, before the call's baseline.
        ("viaSubList", LIST_SIZE, CLEAR, false),
    ];
    let oracle: std::collections::BTreeMap<&str, &str> = VIEWS_ORACLE
        .lines()
        .map(|line| line.split_once('=').unwrap())
        .collect();
    assert_eq!(oracle.len(), rows.len(), "one oracle line per row");
    let mut failures = Vec::new();
    for &(name, read, opaque, refused) in rows {
        let java = oracle[name];
        let mut host = fixture.jar.seed_host(StdHost::new());
        let answer = fixture.jar.invoke_method_with_args(
            "demo/Probe",
            name,
            "()Ljava/lang/String;",
            None,
            &[],
            &mut host,
        );
        let calls = host.unknown_host_calls();
        let count = |member: &str| -> usize {
            calls
                .iter()
                .filter(|(call, _)| call == member)
                .map(|(_, n)| n)
                .sum()
        };
        eprintln!("{name}: Java={java}, Decaf={answer:?}, calls={calls:?}");
        let refused_here = matches!(&answer, Err(NativeError::UnknownValueUsed { call })
            if format!("{}#{}{}", call.owner, call.name, call.descriptor) == read);
        if count(opaque) != 1 || count(read) != 1 || refused != refused_here {
            failures.push(format!(
                "{name}: opaque={} read={} refused_here={refused_here}: {answer:?}",
                count(opaque),
                count(read)
            ));
        }
        if !refused && answer.is_err() {
            failures.push(format!("{name}: unexpected error {answer:?}"));
        }
    }
    assert!(
        failures.is_empty(),
        "uncounted backing reads:\n{}",
        failures.join("\n")
    );
}

#[test]
fn saturation_cost_with_ten_thousand_retained_collections() {
    let mut host = StdHost::new();
    let retained: Vec<_> = (0..10_000)
        .map(|_| {
            host.make_collection("java/util/ArrayList", Vec::new())
                .unwrap()
        })
        .collect();
    let first = std::time::Instant::now();
    host.mark_all_host_collections_uncertain();
    let first_elapsed = first.elapsed();
    let start = std::time::Instant::now();
    for _ in 0..100 {
        host.mark_all_host_collections_uncertain();
    }
    let elapsed = start.elapsed();
    assert!(
        elapsed < first_elapsed * 20,
        "repeated saturation must not rescan the table: first={first_elapsed:?}, repeat100={elapsed:?}"
    );
    let fresh = host
        .make_collection("java/util/ArrayList", Vec::new())
        .unwrap();
    host.mark_all_host_collections_uncertain();
    if let horizon_native_java::Value::Host(handle) = fresh {
        assert!(host.is_host_collection_uncertain(handle.key()));
    }
    eprintln!(
        "SATURATION_US_PER_CALL={:.3}, retained={}",
        elapsed.as_secs_f64() * 1e4,
        retained.len()
    );
}

const CLINIT_PROBE: &str = include_str!("fixtures/reachable_review/ClinitProbe.java");
const INIT: &str = include_str!("fixtures/reachable_review/Init.java");
const CLINIT_ORACLE: &str = include_str!("fixtures/reachable_review/clinit.txt");
/// A modelled library's static, left out of the jar like a real one.
const ARRAY_UTILS: &str = "package org.apache.commons.lang3; \
     public class ArrayUtils { public static final String[] EMPTY_STRING_ARRAY = new String[0]; }";
/// The loader's own classes, left out of the jar like real ones.
const MOD_INITIALIZER: &str = "package net.fabricmc.api; \
     public interface ModInitializer { void onInitialize(); }";
const EVENTS: &str = "package net.fabricmc.api; \
     public class Events { public static final Object EVENT = new Object(); }";

/// #716: an omitted class's `<clinit>` taints what it can reach, on its first
/// trigger only. `clinit.txt` is Java 25's answer for each row, one JVM per row
/// (`javac --release 25` over `ClinitProbe.java` as `demo/Probe.java`,
/// `Init.java`, the `ArrayUtils` stub and a `Main` that prints `row=answer`,
/// run with `LC_ALL=en_US.UTF-8`).
#[test]
fn an_omitted_class_initializer_taints_what_it_can_reach_once() {
    let fixture = javac_fixture::Fixture::build(
        "reachable-review-clinit",
        &[
            ("demo/Probe.java", CLINIT_PROBE),
            ("lib/Init.java", INIT),
            ("org/apache/commons/lang3/ArrayUtils.java", ARRAY_UTILS),
            ("net/fabricmc/api/ModInitializer.java", MOD_INITIALIZER),
            ("net/fabricmc/api/Events.java", EVENTS),
        ],
    );
    const SIZE: &str = "java/util/List#size()I";
    // (row, whether its `size()` must count, the trigger and its count)
    let rows: &[(&str, bool, Option<(&str, usize)>)] = &[
        ("getStatic", true, Some(("lib/Init$Get#XI", 1))),
        ("putStatic", true, Some(("lib/Init$Put#YI", 1))),
        // The written value is kept, so only the write is counted.
        ("putThenGet", false, Some(("lib/Init$Read#YI", 1))),
        ("newObject", true, Some(("lib/Init$Make#<clinit>()V", 1))),
        ("superClass", true, Some(("lib/Init$Base#<clinit>()V", 1))),
        ("invokeStatic", true, Some(("lib/Init$Call#touch()V", 1))),
        ("secondGet", false, Some(("lib/Init$Once#XI", 2))),
        ("inheritedThenOwn", true, Some(("lib/Init$Child#CI", 1))),
        ("secondPut", false, Some(("lib/Init$Twice#YI", 2))),
        ("constant", false, None),
        ("jdkStatic", false, None),
        ("libraryStatic", false, None),
        ("ctorRef", true, Some(("lib/Init$Ref#<clinit>()V", 1))),
        (
            "ctorRefFunction",
            true,
            Some(("lib/Init$RefArg#<clinit>()V", 1)),
        ),
        (
            "ctorRefStream",
            true,
            Some(("lib/Init$RefMap#<clinit>()V", 1)),
        ),
        (
            "subCtorRef",
            true,
            Some(("lib/Init$RefBase#<clinit>()V", 1)),
        ),
        ("staticRef", true, Some(("lib/Init$CallRef#touch()V", 1))),
        // A superinterface only taints: whether Java initializes it is not known.
        ("interfaceNew", true, None),
        ("interfaceStaticCall", true, None),
        ("interfaceThroughInterface", true, None),
        (
            "interfaceField",
            true,
            Some(("demo/Probe$FieldImpl#FLjava/lang/Object;", 1)),
        ),
        (
            "interfaceFieldLater",
            true,
            Some(("demo/Probe$LaterImpl#FLjava/lang/Object;", 1)),
        ),
        (
            "interfaceFieldOfInterface",
            true,
            Some(("demo/Probe$FieldsChild#FLjava/lang/Object;", 1)),
        ),
        (
            "superInterfaceField",
            true,
            Some(("demo/Probe$HeldSub#FLjava/lang/Object;", 1)),
        ),
        // Counted though Java answers 1: whether the interface declares a default
        // method cannot be known.
        ("interfaceWithoutDefault", true, None),
        ("knownInterfaces", false, None),
        ("loaderStatic", false, None),
        ("inheritedPut", false, Some(("demo/Probe$PutSub#XI", 1))),
        (
            "inheritedPutTaints",
            true,
            Some(("demo/Probe$PutSub#XI", 1)),
        ),
    ];
    let oracle: std::collections::BTreeMap<&str, &str> = CLINIT_ORACLE
        .lines()
        .map(|line| line.split_once('=').unwrap())
        .collect();
    assert_eq!(oracle.len(), rows.len(), "one oracle line per row");
    let mut failures = Vec::new();
    for &(name, read_counts, trigger) in rows {
        let java = oracle[name];
        let mut host = fixture.jar.seed_host(StdHost::new());
        let answer = fixture.jar.invoke_method_with_args(
            "demo/Probe",
            name,
            "()Ljava/lang/String;",
            None,
            &[],
            &mut host,
        );
        let calls = host.unknown_host_calls();
        let count = |member: &str| -> usize {
            calls
                .iter()
                .filter(|(call, _)| call == member)
                .map(|(_, n)| n)
                .sum()
        };
        eprintln!("{name}: Java={java}, Decaf={answer:?}, calls={calls:?}");
        if count(SIZE) != usize::from(read_counts) {
            failures.push(format!("{name}: size() counted {}", count(SIZE)));
        }
        if let Some((member, times)) = trigger
            && count(member) != times
        {
            failures.push(format!("{name}: {member} counted {}", count(member)));
        }
        let exact =
            matches!(&answer, Ok(horizon_native_java::Value::Ref(Some(text))) if text == java);
        if answer.is_err() || (!read_counts && !exact) {
            failures.push(format!("{name}: Java={java}, Decaf={answer:?}"));
        }
    }
    assert!(failures.is_empty(), "{}", failures.join("\n"));
}
