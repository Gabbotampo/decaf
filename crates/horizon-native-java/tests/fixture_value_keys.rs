//! Lookups by value on `ConcurrentHashMap`, `Hashtable`, `WeakHashMap`,
//! `CopyOnWriteArraySet` and `Collections.newSetFromMap` (`value_keys.rs`):
//! records, `new UUID(..)`, lists, entries and jar classes are found as the
//! JDK finds them, with `hashCode`/`equals` run in its order and direction.
//!
//! `fixtures/value_keys/expected.txt` is OpenJDK 25's output for
//! `Probe.java` (`javac --release 21`, one `name<TAB>result` line per method).

#[path = "support/javac_fixture.rs"]
mod javac_fixture;

use horizon_native_java::{NativeError, StdHost, Value};
use javac_fixture::Fixture;

const PROBE: &str = include_str!("fixtures/value_keys/Probe.java");
const EXPECTED: &str = include_str!("fixtures/value_keys/expected.txt");

/// Methods whose answer is not known and must be counted: two same-hash keys
/// with jar `equals`, and `BigInteger` keys.
const COUNTED: [&str; 2] = ["sharedHash", "bigKeys"];

fn run(fixture: &Fixture, method: &str) -> (Result<Value, NativeError>, Vec<String>) {
    let mut host = fixture.jar.seed_host(StdHost::new());
    let answer = fixture.jar.invoke_method_with_args(
        "demo/Probe",
        method,
        "()Ljava/lang/String;",
        None,
        &[],
        &mut host,
    );
    let counted = host
        .unknown_host_calls()
        .iter()
        .map(|call| call.0.clone())
        .collect();
    (answer, counted)
}

#[test]
fn keys_are_found_by_value_as_jdk_25_finds_them() {
    let fixture = Fixture::build("value-keys", &[("demo/Probe.java", PROBE)]);
    let mut wrong = Vec::new();
    for line in EXPECTED.lines() {
        let (method, expected) = line.split_once('\t').expect("name and result");
        let (answer, counted) = run(&fixture, method);
        if COUNTED.contains(&method) {
            if counted.is_empty() {
                wrong.push(format!("{method}: not counted, {answer:?}"));
            }
            continue;
        }
        if !counted.is_empty() {
            wrong.push(format!("{method}: counted {counted:?}"));
        }
        match answer {
            Ok(Value::Ref(Some(text))) if *text == *expected => {}
            other => wrong.push(format!("{method}:\n  jdk  {expected}\n  here {other:?}")),
        }
    }
    assert!(wrong.is_empty(), "{}", wrong.join("\n"));
}
