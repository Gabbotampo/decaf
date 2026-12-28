//! Writes through `List.reversed()` reach the list, and a reversed
//! `LinkedList` compares its elements as Java does (#763).
//!
//! `fixtures/reversed_writes/demo/Probe.java` runs unchanged on both sides:
//! its `main` on JDK 25 is `java25.txt`.

#[path = "support/javac_fixture.rs"]
mod javac_fixture;

use horizon_native_java::{StdHost, Value};

const ORACLE: &str = include_str!("fixtures/reversed_writes/java25.txt");

const ROWS: &[&str] = &[
    "add",
    "arrayRecords",
    "asCollection",
    "clear",
    "cmeListAdd",
    "cmeListRemoveIf",
    "cmeSort",
    "cmeViewAdd",
    "cmeViewOwnAdd",
    "cmeViewSet",
    "cmeViewSubList",
    "collectionSort",
    "controls",
    "emptyImmutableView",
    "ends",
    "fixedRemovals",
    "fixedViewNoOps",
    "forEachAdding",
    "forEachRemovingLast",
    "immutableView",
    "linkedEquals",
    "linkedRecords",
    "removeIf",
    "removeIfNested",
    "removeIfNone",
    "removeIfOrder",
    "removeIfShrinks",
    "removeIfThrows",
    "retainRecords",
    "reverse",
    "sort",
    "sortSubListView",
    "subAdd",
    "subClear",
    "subListForEachLast",
    "subListIndexedWrites",
    "subListOfSubList",
    "subListRemoveIfOrder",
    "subSet",
    "subSub",
    "viewIndexFailures",
    "staleViewSubList",
    "clearOfEmpty",
    "setSeenBySubList",
    "viewClasses",
    "nullCallbacks",
    "singletonSubList",
    "linkedEnds",
    "sortByNaturalOrder",
    "hashWhileGrowing",
    "removeIfRemovalsOnly",
    "synchronizedSwitch",
    "emptyViewTakes",
    "staleViewContainsNothing",
];

/// Rows whose `removeIf` predicate may move the list to another array: the
/// elements it gets after that are not known, so the row is counted.
const COUNTED: &[&str] = &[
    "removeIfSetThenGrow",
    "removeIfGrowThenRemove",
    "removeIfTrim",
    "removeIfGrowsThenShrinks",
];

#[test]
fn writes_through_a_reversed_view_answer_as_java() {
    let fixture = javac_fixture::Fixture::build(
        "reversed-writes",
        &[(
            "demo/Probe.java",
            include_str!("fixtures/reversed_writes/demo/Probe.java"),
        )],
    );
    let mut failures = Vec::new();
    for row in ROWS.iter().chain(COUNTED) {
        let expected = ORACLE
            .lines()
            .find_map(|line| line.strip_prefix(row)?.strip_prefix('='))
            .unwrap_or_else(|| panic!("no oracle line for {row}"));
        let mut host = fixture.jar.seed_host(StdHost::new());
        let answer = fixture.jar.invoke_method_with_args(
            "demo/Probe",
            row,
            "()Ljava/lang/String;",
            None,
            &[],
            &mut host,
        );
        let unknown = host.unknown_host_calls();
        match answer {
            _ if COUNTED.contains(row) && !unknown.is_empty() => {}
            Ok(Value::Ref(Some(text)))
                if !COUNTED.contains(row) && text == expected && unknown.is_empty() => {}
            other => failures.push(format!("{row}: {other:?} {unknown:?}\n  java: {expected}")),
        }
    }
    assert!(failures.is_empty(), "{}", failures.join("\n"));
}
