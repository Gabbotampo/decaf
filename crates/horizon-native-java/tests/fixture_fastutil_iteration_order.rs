//! A fastutil collection that keeps no insertion order is not read in the
//! host's: a call that shows its order is counted.

#[path = "support/javac_fixture.rs"]
mod javac_fixture;

use horizon_native_java::{StdHost, Value};

const PROBE: &str = include_str!("fixtures/fastutil_iteration_order/demo/Probe.java");
const JAVA25: &str = include_str!("fixtures/fastutil_iteration_order/java25.txt");
const COUNTED: &str = include_str!("fixtures/fastutil_iteration_order/counted.txt");

macro_rules! stub {
    ($path:literal, $file:literal) => {
        (
            concat!("it/unimi/dsi/fastutil/", $path, ".java"),
            include_str!(concat!(
                "fixtures/fastutil_iteration_order/platform/",
                $file,
                ".java"
            )),
        )
    };
}

const STUBS: [(&str, &str); 10] = [
    stub!(
        "objects/Object2ObjectOpenHashMap",
        "Object2ObjectOpenHashMap"
    ),
    stub!(
        "objects/Object2ObjectLinkedOpenHashMap",
        "Object2ObjectLinkedOpenHashMap"
    ),
    stub!("objects/Object2ObjectArrayMap", "Object2ObjectArrayMap"),
    stub!("objects/Object2ObjectAVLTreeMap", "Object2ObjectAVLTreeMap"),
    stub!(
        "objects/Reference2ObjectOpenHashMap",
        "Reference2ObjectOpenHashMap"
    ),
    stub!("objects/ObjectOpenHashSet", "ObjectOpenHashSet"),
    stub!("objects/ObjectLinkedOpenHashSet", "ObjectLinkedOpenHashSet"),
    stub!("objects/ObjectArraySet", "ObjectArraySet"),
    stub!("objects/ObjectRBTreeSet", "ObjectRBTreeSet"),
    stub!("ints/IntOpenHashSet", "IntOpenHashSet"),
];

/// Each row is either counted, or answers as Java does with no count. A counted
/// row marked `exact` answers as Java does as well.
fn check(fixture: &javac_fixture::Fixture) {
    let counted: Vec<&str> = COUNTED.lines().collect();
    let mut failures = Vec::new();
    for (name, expected) in JAVA25.lines().map(|line| line.split_once('=').unwrap()) {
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
        let row = counted
            .iter()
            .map(|line| line.split_once(' ').unwrap_or((line, "")))
            .find(|(counted, _)| *counted == name);
        let answers = matches!(&answer, Ok(Value::Ref(Some(text))) if text == expected);
        if row.is_some() && calls.is_empty() {
            failures.push(format!("{name}: not counted, answered {answer:?}"));
        }
        // An order read is listed and nothing else: embedders void a whole
        // shape, menu or item use when this count moves.
        if row.is_some_and(|(_, mark)| mark == "exact")
            && (host.unknown_host_call_count() != 0 || !host.answered_host_calls().is_empty())
        {
            failures.push(format!("{name}: the order read moved the count"));
        }
        if row.is_none_or(|(_, mark)| mark == "exact") && !answers
            || row.is_none() && !calls.is_empty()
        {
            failures.push(format!(
                "{name}: {answer:?}, expected {expected}; {calls:?}"
            ));
        }
    }
    assert!(failures.is_empty(), "{}", failures.join("\n"));
}

/// A strict host refuses an order read as it does any counted call.
fn check_strict(fixture: &javac_fixture::Fixture) {
    for name in ["keySet", "toText", "insideCompute"] {
        let mut host = fixture
            .jar
            .seed_host(StdHost::new().with_strict_unknown_host_calls());
        let answer = fixture.jar.invoke_method_with_args(
            "demo/Probe",
            name,
            "()Ljava/lang/String;",
            None,
            &[],
            &mut host,
        );
        assert!(answer.is_err(), "{name}: {answer:?}");
        assert!(!host.unknown_host_calls().is_empty(), "{name}");
    }
}

#[test]
fn showing_the_order_of_an_unordered_fastutil_collection_is_counted() {
    let mut sources = vec![("demo/Probe.java", PROBE)];
    sources.extend(STUBS);
    let fixture = javac_fixture::Fixture::build("fastutil-iteration-order", &sources);
    check(&fixture);
    check_strict(&fixture);
}

#[test]
#[ignore = "requires the real fastutil 8.5.18 jar in FASTUTIL_JAR"]
fn showing_the_order_of_a_real_fastutil_collection_is_counted() {
    check(&javac_fixture::Fixture::build_with_classpath(
        "fastutil-iteration-order-real",
        &[("demo/Probe.java", PROBE)],
        javac_fixture::required_real_jar(&["FASTUTIL_JAR"]),
    ));
}
