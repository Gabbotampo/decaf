//! The bytes a writer puts into a sink: `OutputStreamWriter`, `BufferedWriter`, `PrintWriter` and
//! `PrintStream` over a `ByteArrayOutputStream` or a file, `Files.newBufferedWriter`,
//! `String.getBytes`, for every charset the model encodes (`UTF-8`, `UTF-16` with its byte-order
//! mark, `UTF-16BE`, `UTF-16LE`, `US-ASCII`, `ISO-8859-1`), by `Charset` and by name.
//!
//! `fixtures/utf16_writer_bom/` holds the probe, its raw JDK 25 output (`java25.txt`, one line
//! per row) and its README. A row is one route, one charset and one text; its line is the hex of
//! the bytes the sink holds. The test runs every row in the runtime and holds it to this: a row
//! answers exactly the JDK's line or it is counted as an unknown host call, never anything else
//! (`answered.txt` lists the rows that are answered, so a row that stops being answered, or
//! starts to be, is a decision someone makes in this file's diff).
//!
//! Before the fix `new OutputStreamWriter(new ByteArrayOutputStream(), UTF_16)` wrote the one
//! byte `41` for "A" where Java writes `FE FF 00 41`, and 489 of its 1130 rows were silently
//! wrong: the charset name routes took every name for UTF-8, a `ByteArrayOutputStream` always
//! answered its text as UTF-8 whatever the writer's charset, a writer's unflushed text was read
//! as written, `append(char)` wrote the number, `write(int)` of a surrogate half wrote U+FFFD.

#[path = "support/javac_fixture.rs"]
mod javac_fixture;

use horizon_native_java::{StdHost, Value};
use javac_fixture::Fixture;
use std::collections::HashSet;

const PROBE: &str = include_str!("fixtures/utf16_writer_bom/demo/Probe.java");
const ORACLE: &str = include_str!("fixtures/utf16_writer_bom/java25.txt");
const ANSWERED: &str = include_str!("fixtures/utf16_writer_bom/answered.txt");

struct Runner {
    fixture: Fixture,
    host: StdHost,
}

impl Runner {
    fn new(name: &str) -> Self {
        let fixture = Fixture::build(name, &[("demo/Probe.java", PROBE)]);
        let host = fixture.jar.seed_host(StdHost::new());
        Self { fixture, host }
    }

    /// Row `index`: the runtime's line and how many unknown host calls it counted. A row that
    /// uses the opaque result of a counted call ends in an error (`ERR ...`) and is counted.
    fn row(&mut self, index: usize) -> (String, usize) {
        let before = self.host.unknown_host_call_count();
        let result = self.fixture.jar.invoke_method_with_args(
            "demo/Probe",
            "row",
            "(I)Ljava/lang/String;",
            None,
            &[Value::Int(index as i32)],
            &mut self.host,
        );
        let line = match result {
            Ok(Value::Ref(Some(line))) => line,
            Ok(other) => panic!("row {index} did not return a string: {other:?}"),
            Err(error) => format!("ERR {error}"),
        };
        (line, self.host.unknown_host_call_count() - before)
    }

    fn key_row(&mut self, key: &str) -> (String, usize) {
        let index = ORACLE
            .lines()
            .position(|line| line.split_once('=').is_some_and(|(row, _)| row == key))
            .unwrap_or_else(|| panic!("no row {key}"));
        self.row(index)
    }
}

fn answered() -> HashSet<&'static str> {
    ANSWERED.lines().collect()
}

/// Every `slices`-th row from `slice` is exactly the JDK's line or counted, and is counted
/// unless `answered.txt` lists it.
fn check_slice(slice: usize, slices: usize) {
    let answered = answered();
    let mut runner = Runner::new(&format!("utf16-writer-bom-{slice}"));
    let lines = ORACLE.lines().collect::<Vec<_>>();
    let mut wrong = Vec::new();
    for (index, oracle) in lines
        .iter()
        .enumerate()
        .filter(|(i, _)| i % slices == slice)
    {
        let key = oracle.split_once('=').unwrap().0;
        let (line, counted) = runner.row(index);
        if counted == 0 {
            if line != *oracle {
                wrong.push(format!(
                    "SILENTLY WRONG {key}\n   java: {oracle}\n  decaf: {line}"
                ));
            } else if !answered.contains(key) {
                wrong.push(format!("answered, but not in answered.txt: {key}"));
            }
        } else if answered.contains(key) {
            wrong.push(format!("in answered.txt, but counted {counted}: {key}"));
        }
    }
    assert!(
        wrong.is_empty(),
        "{} rows:\n{}",
        wrong.len(),
        wrong.join("\n")
    );
}

#[test]
fn rows_slice_0_answer_the_jdk_line_or_are_counted() {
    check_slice(0, 4);
}

#[test]
fn rows_slice_1_answer_the_jdk_line_or_are_counted() {
    check_slice(1, 4);
}

#[test]
fn rows_slice_2_answer_the_jdk_line_or_are_counted() {
    check_slice(2, 4);
}

#[test]
fn rows_slice_3_answer_the_jdk_line_or_are_counted() {
    check_slice(3, 4);
}

#[test]
fn every_listed_row_exists_and_the_oracle_has_no_duplicates() {
    let keys = ORACLE
        .lines()
        .map(|line| line.split_once('=').unwrap().0)
        .collect::<Vec<_>>();
    let unique = keys.iter().collect::<HashSet<_>>();
    assert_eq!(unique.len(), keys.len());
    for key in answered() {
        assert!(unique.contains(&key), "answered.txt names no row: {key}");
    }
}

#[test]
fn a_utf16_writer_over_a_byte_array_writes_the_byte_order_mark_once() {
    let mut runner = Runner::new("utf16-writer-bom-headline");
    // The reported case: "A" through `OutputStreamWriter(ByteArrayOutputStream, UTF_16)`.
    assert_eq!(
        runner.key_row("bos.osw.cs|UTF-16|ascii"),
        ("bos.osw.cs|UTF-16|ascii=feff0041".to_owned(), 0)
    );
    // By charset name, through a `BufferedWriter`, a `PrintWriter` and a `PrintStream`.
    for (row, line) in [
        ("bos.osw.name|UTF-16|bmp", "feff00e94e2d"),
        ("bos.buf|UTF-16|emoji", "feffd83dde00"),
        ("bos.pw.cs|UTF-16|ascii", "feff0041"),
        ("bos.ps.name|UTF-16|bmp", "feff00e94e2d"),
        // The mark comes with the first unit written: once per writer, never for no text.
        ("bos.osw.multi|UTF-16|bmp", "feff00e94e2d00e94e2d005a"),
        ("bos.osw.cs|UTF-16|empty", "-"),
        ("str.getbytes.cs|UTF-16|empty", "-"),
        ("file.writestring|UTF-16|empty", "-"),
        // Big-endian without a mark, little-endian without a mark.
        ("bos.osw.cs|UTF-16BE|ascii", "0041"),
        ("bos.osw.name|UTF-16LE|ascii", "4100"),
    ] {
        let (result, counted) = runner.key_row(row);
        assert_eq!(result, format!("{row}={line}"));
        assert_eq!(counted, 0, "{row}");
    }
}

#[test]
fn the_same_writer_over_a_file_is_the_same_bytes() {
    let mut runner = Runner::new("utf16-writer-bom-file");
    for (row, line) in [
        ("file.osw.nio.cs|UTF-16|ascii", "feff0041"),
        ("file.osw.name|UTF-16|bmp", "feff00e94e2d"),
        ("file.ps.fos|UTF-16|emoji", "feffd83dde00"),
        ("file.pw.name|UTF-16LE|bmp", "e9002d4e"),
        ("file.bw.nio|UTF-16|ascii", "feff0041"),
    ] {
        let (result, counted) = runner.key_row(row);
        assert_eq!(result, format!("{row}={line}"));
        assert_eq!(counted, 0, "{row}");
    }
}

#[test]
fn rows_that_cannot_be_shown_exact_stay_counted() {
    let mut runner = Runner::new("utf16-writer-bom-counted");
    for row in [
        // A character the charset cannot encode: Java writes a replacement byte.
        "bos.osw.cs|US-ASCII|bmp",
        "bos.osw.cs|ISO-8859-1|emoji",
        // A lone surrogate is text the model cannot hold.
        "bos.osw.cs|UTF-16|lone",
        "bos.osw.int|UTF-8|emoji",
        "bos.osw.append|UTF-8|emoji",
        // Text a writer still holds back: nothing reaches the stream before a flush.
        "bos.osw.unflushed|UTF-8|bmp",
        "bos.osw.unflushed|UTF-16|ascii",
        "bos.size.unflushed|UTF-8|ascii",
        "bos.osw.innerflush|UTF-8|bmp",
        "bos.pw.noflush|UTF-16|bmp",
        // More text than the encoder's 8192-byte buffer holds back.
        "bos.osw.big|UTF-8|bmp",
        "file.osw.big|UTF-16|bmp",
        // Two writers, each with its own buffer and byte-order mark, over one stream.
        "bos.osw.twowriters|UTF-8|bmp",
        "bos.osw.twowriters|UTF-16|bmp",
        // Raw bytes written around the writers.
        "bos.raw.int|UTF-8|bmp",
        "bos.raw.mixed|UTF-8|bmp",
        "bos.ps.writebytes|UTF-16|bmp",
        // The stream's other readers, and bytes that decode to other text.
        "bos.tostring.cs|UTF-8|ascii",
        "bos.tostring.name|UTF-16|bmp",
        "bos.tostring|UTF-16|ascii",
        "bos.osw.reuse|UTF-8|bmp",
        // A charset the model does not encode, and a name it does not know.
        "bos.osw.other.name|UTF-8|bmp",
        "bos.osw.utf32|UTF-16|bmp",
        // A closed PrintWriter and PrintStream swallow the error into checkError.
        "bos.pw.afterclose|UTF-8|bmp",
        "bos.ps.afterclose|UTF-16|bmp",
    ] {
        let (_, counted) = runner.key_row(row);
        assert!(counted > 0, "{row} was answered");
    }
}

#[test]
fn rows_that_were_silently_wrong_are_answered_now() {
    let mut runner = Runner::new("utf16-writer-bom-fixed");
    for (row, line) in [
        // `append(char)` wrote the number, `append(csq, start, end)` the whole sequence.
        ("bos.osw.append|UTF-8|bmp", "c3a9e4b8ad5ac3a9"),
        // `print(char[])` wrote nothing.
        (
            "bos.pw.kinds|UTF-8|bmp",
            "5a3635747275657172c3a9e4b8ad312e35370a",
        ),
        // `write(int)` takes the low 16 bits as one unit.
        ("bos.osw.intbig|UTF-8|bmp", "ef988041"),
        // Writes after close: the encoder's own message, and a `StringWriter` stays open.
        (
            "bos.osw.writeafterclose|UTF-8|bmp",
            "c3a9e4b8ad Stream closed",
        ),
        ("sw.close.write|UTF-8|bmp", "00e9 4e2d 005a"),
        // `PrintStream` passes every print straight to its file.
        ("file.ps.unflushed|UTF-8|bmp", "c3a9e4b8ad c3a9e4b8ad"),
    ] {
        let (result, counted) = runner.key_row(row);
        assert_eq!(result, format!("{row}={line}"));
        assert_eq!(counted, 0, "{row}");
    }
}
