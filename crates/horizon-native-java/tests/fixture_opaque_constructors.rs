//! A constructor no model answers is a counted call (#720): it taints what it can reach,
//! as an opaque method does. `Object.<init>` and the other JDK constructors without
//! parameters that `src/pure_jdk.rs` measured stay exact. One given only plain values or
//! primitive arrays is counted but changes nothing else. `lib/Sink` is left out of the
//! probe jar. `java25.txt` is captured on JDK 25, one JVM per row.

#[path = "support/javac_fixture.rs"]
mod javac_fixture;

use horizon_native_java::{NativeError, StdHost, Value};

const PROBE: &str = include_str!("fixtures/opaque_constructors/Probe.java");
const SINK: &str = include_str!("fixtures/opaque_constructors/Sink.java");
const JAVA25: &str = include_str!("fixtures/opaque_constructors/java25.txt");
const SIZE: &str = "java/util/List#size()I";

/// What a row must show besides its oracle line. The named calls are all it may count.
enum Expect {
    /// Java's answer, with these calls counted.
    Exact(&'static [&'static str]),
    /// These calls counted; the answer is not Java's.
    Counted(&'static [&'static str]),
}
use Expect::{Counted, Exact};

const ROWS: &[(&str, Expect)] = &[
    (
        "argument",
        Counted(&[SIZE, "lib/Sink#<init>(Ljava/util/List;)V"]),
    ),
    (
        "nested",
        Counted(&[SIZE, "lib/Sink#<init>(Ljava/util/Map;)V"]),
    ),
    ("programStatic", Counted(&[SIZE, "lib/Sink#<init>()V"])),
    (
        "keptThenFlushed",
        Counted(&[
            SIZE,
            "lib/Sink#<init>(Ljava/lang/Object;Z)V",
            "lib/Sink#flush()V",
        ]),
    ),
    (
        "throwing",
        Counted(&[SIZE, "lib/Sink#<init>(Ljava/util/List;I)V"]),
    ),
    (
        "superArgument",
        Counted(&[SIZE, "lib/Sink$Base#<init>(Ljava/util/List;)V"]),
    ),
    (
        "superCallsOverride",
        Counted(&[SIZE, "lib/Sink$Base#<init>()V"]),
    ),
    (
        "anonymousSuper",
        Counted(&[SIZE, "lib/Sink$Base#<init>(Ljava/util/List;)V"]),
    ),
    (
        "capturedByAnonymous",
        Counted(&[SIZE, "lib/Sink$Base#<init>()V"]),
    ),
    (
        "superField",
        Counted(&[
            "demo/Probe$Titled#titleLjava/lang/String;",
            "lib/Sink$Named#<init>()V",
        ]),
    ),
    (
        "constructorReference",
        Counted(&[SIZE, "lib/Sink#<init>(Ljava/util/List;)V"]),
    ),
    ("supplierReference", Counted(&[SIZE, "lib/Sink#<init>()V"])),
    (
        "streamReference",
        Counted(&[SIZE, "lib/Sink#<init>(Ljava/util/List;)V"]),
    ),
    (
        "reflective",
        Counted(&[
            "java/lang/reflect/Constructor#newInstance([Ljava/lang/Object;)Ljava/lang/Object;",
            SIZE,
        ]),
    ),
    (
        "unrelatedLocal",
        Exact(&["lib/Sink#<init>(Ljava/util/List;)V"]),
    ),
    (
        "textArgument",
        Exact(&["lib/Sink#<init>(Ljava/lang/String;)V"]),
    ),
    ("plainObject", Exact(&[])),
    ("plainClass", Exact(&[])),
    ("plainRecord", Exact(&[])),
    ("plainEnum", Exact(&[])),
    ("plainThrowable", Exact(&[])),
    ("abstractList", Exact(&[])),
    ("jdkNoArguments", Exact(&[])),
    (
        "jdkPlainValues",
        Exact(&["java/text/FieldPosition#<init>(I)V"]),
    ),
    (
        "jdkRejectsValue",
        Counted(&[
            "java/text/SimpleDateFormat#<init>(Ljava/lang/String;)V",
            "java/util/concurrent/Semaphore#<init>(I)V",
        ]),
    ),
    (
        "jdkKeepsList",
        Counted(&[
            "java/lang/ProcessBuilder#<init>(Ljava/util/List;)V",
            "java/lang/ProcessBuilder#command()Ljava/util/List;",
        ]),
    ),
    (
        "jdkCallsOverride",
        Counted(&[SIZE, "java/util/Random#<init>()V"]),
    ),
    (
        "jdkPrimitiveArray",
        Exact(&["javax/crypto/spec/SecretKeySpec#<init>([BLjava/lang/String;)V"]),
    ),
    ("jdkLogFormatter", Exact(&[])),
    ("jdkBox", Counted(&["java/lang/Integer#<init>(I)V"])),
    ("jdkJoinerPlain", Exact(&[])),
    (
        "jdkJoinerBuilder",
        Counted(&[
            SIZE,
            "java/util/StringJoiner#<init>(Ljava/lang/CharSequence;)V",
        ]),
    ),
    (
        "jdkJoinerNull",
        Counted(&["java/util/StringJoiner#<init>(Ljava/lang/CharSequence;)V"]),
    ),
    ("jdkEvent", Exact(&[])),
    (
        "jdkEventNull",
        Counted(&["java/util/EventObject#<init>(Ljava/lang/Object;)V"]),
    ),
    ("jdkDate", Exact(&["java/util/Date#<init>(J)V"])),
];

#[test]
fn an_unmodelled_constructor_is_a_counted_opaque_call() {
    let fixture = javac_fixture::Fixture::build(
        "opaque-constructors",
        &[("demo/Probe.java", PROBE), ("lib/Sink.java", SINK)],
    );
    let oracle: Vec<(&str, &str)> = JAVA25
        .lines()
        .map(|line| line.split_once('=').unwrap())
        .collect();
    let names: Vec<&str> = ROWS.iter().map(|(name, _)| *name).collect();
    assert_eq!(
        oracle.iter().map(|(name, _)| *name).collect::<Vec<_>>(),
        names
    );
    let mut failures = Vec::new();
    for ((name, expect), (_, java)) in ROWS.iter().zip(oracle) {
        let mut host = fixture.jar.seed_host(StdHost::new());
        let answer = fixture.jar.invoke_method_with_args(
            "demo/Probe",
            name,
            "()Ljava/lang/String;",
            None,
            &[],
            &mut host,
        );
        let mut calls = host.unknown_host_calls();
        // Whether `new` also counts the initializer of an omitted class is another matter (#760).
        calls.retain(|(call, _)| !(call.starts_with("lib/") && call.ends_with("#<clinit>()V")));
        calls.sort();
        let (Exact(want) | Counted(want)) = expect;
        let mut want: Vec<(String, usize)> = want.iter().map(|c| (c.to_string(), 1)).collect();
        want.sort();
        let ran = match expect {
            Exact(_) => matches!(&answer, Ok(Value::Ref(Some(text))) if text == java),
            Counted(_) => matches!(&answer, Ok(_) | Err(NativeError::UnknownValueUsed { .. })),
        };
        if !ran || calls != want {
            failures.push(format!("{name}: Java={java}, {answer:?}, {calls:?}"));
        }
    }
    assert!(failures.is_empty(), "{}", failures.join("\n"));
}
