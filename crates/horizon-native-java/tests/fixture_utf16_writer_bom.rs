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

impl Runner {
    /// Every row of `keys` answers exactly the JDK's line and counts nothing.
    fn assert_exact(&mut self, keys: &[&str]) {
        for key in keys {
            let oracle = ORACLE
                .lines()
                .find(|line| line.starts_with(&format!("{key}=")))
                .unwrap_or_else(|| panic!("no row {key}"));
            let (line, counted) = self.key_row(key);
            assert_eq!(line, oracle, "{key}");
            assert_eq!(counted, 0, "{key} counted");
        }
    }

    /// Every row of `keys` is counted as an unknown host call.
    fn assert_counted(&mut self, keys: &[&str]) {
        for key in keys {
            let (_, counted) = self.key_row(key);
            assert!(counted > 0, "{key} was answered");
        }
    }
}

#[test]
fn autoflush_and_check_error_over_a_file_publish_the_text() {
    let mut runner = Runner::new("utf16-writer-bom-autoflush");
    // The file holds `println`'s text (and has its length) with no flush or close: Java wrote
    // `610a` where the file read empty.
    assert_eq!(
        runner.key_row("file.pw.autoflush.fos|UTF-8|bmp"),
        (
            "file.pw.autoflush.fos|UTF-8|bmp=c3a9e4b8ad0a 6 c3a9e4b8ad0a".to_owned(),
            0
        )
    );
    assert_eq!(
        runner.key_row("file.pw.checkerror|UTF-16|bmp"),
        (
            "file.pw.checkerror|UTF-16|bmp=feff00e94e2d false feff00e94e2d".to_owned(),
            0
        )
    );
    runner.assert_exact(&[
        "file.pw.autoflush.fos|UTF-16|emoji",
        "file.pw.autoflush.fw|UTF-8|bmp",
        "file.pw.autoflush.fw|UTF-16LE|emoji",
        "file.pw.printf.autoflush|UTF-16|bmp",
        "file.pw.checkerror|UTF-8|emoji",
        // Without autoFlush the text stays held back: the file is empty.
        "file.pw.noautoflush|UTF-8|bmp",
        "file.pw.noautoflush|UTF-16|emoji",
    ]);
}

#[test]
fn an_append_writes_its_own_byte_order_mark_after_the_bytes_the_file_holds() {
    let mut runner = Runner::new("utf16-writer-bom-append");
    for (row, line) in [
        // One mark per open: `feff0061feff0062`, where the runtime wrote one.
        (
            "file.ws.append.twice|UTF-16|bmp",
            "12 feff00e94e2dfeff00e94e2d",
        ),
        (
            "file.fw.cs.append.twice|UTF-16|bmp",
            "12 feff00e94e2dfeff00e94e2d",
        ),
        // The bytes already in the file keep their charset: the new text is encoded alone.
        ("file.ws.append.u8|UTF-16|bmp", "feff00e94e2dc3a9"),
        ("file.ws.append.cs.after.u8|UTF-16|bmp", "c3a9feff00e94e2d"),
        ("file.fw.append.default|UTF-16|bmp", "feff00e94e2dc3a9"),
        // `FileWriter(file, charset, true)` appended nothing before: it truncated.
        (
            "file.fw.cs.append.twice|UTF-8|bmp",
            "10 c3a9e4b8adc3a9e4b8ad",
        ),
        ("file.fw.cs.append.pre|UTF-8|bmp", "6 41c3a9e4b8ad"),
        ("file.fw.cs.append.pre|UTF-16|bmp", "7 41feff00e94e2d"),
    ] {
        let (result, counted) = runner.key_row(row);
        assert_eq!(result, format!("{row}={line}"));
        assert_eq!(counted, 0, "{row}");
    }
    runner.assert_exact(&[
        "file.fw.cs.append.str|UTF-16LE|emoji",
        // `append = false` truncates, as the constructors without the flag do.
        "file.fw.cs.append.false|UTF-8|bmp",
        "file.fw.cs.append.false|UTF-16|emoji",
    ]);
    // Several `Files.newBufferedWriter` options, and an overwrite in place, stay counted.
    runner.assert_counted(&[
        "file.bw.nio.append.twice|UTF-8|bmp",
        "file.bw.nio.write.create|UTF-8|bmp",
    ]);
}

#[test]
fn a_writer_over_a_stream_the_runtime_does_not_model_is_counted() {
    let mut runner = Runner::new("utf16-writer-bom-unmodelled-streams");
    // `BufferedWriter(OutputStreamWriter(BufferedOutputStream(FileOutputStream)))` wrote
    // nothing into the file and counted nothing.
    runner.assert_counted(&[
        "file.bw.bos.fos|UTF-8|bmp",
        "file.bw.bos.close|UTF-16|bmp",
        "file.dos.osw|UTF-8|bmp",
        "file.pw.bos|UTF-8|bmp",
        "file.ps.bos|UTF-16|bmp",
        "bos.filter.osw|UTF-8|bmp",
        "bos.gzip.osw|UTF-8|bmp",
        "bos.anon.osw|UTF-16|bmp",
    ]);
}

#[test]
fn closing_a_writer_closes_what_it_wraps() {
    let mut runner = Runner::new("utf16-writer-bom-closed-chain");
    for (row, line) in [
        (
            "bos.osw.innerwrite|UTF-16|bmp",
            "feff00e94e2d Stream closed",
        ),
        ("file.osw.fosclose|UTF-8|bmp", "Stream Closed c3a9e4b8ad"),
        ("file.fw.innerwrite|UTF-8|bmp", "Stream closed c3a9e4b8ad"),
        ("file.pw.innerwrite|UTF-8|bmp", "Stream closed c3a9e4b8ad"),
    ] {
        let (result, counted) = runner.key_row(row);
        assert_eq!(result, format!("{row}={line}"));
        assert_eq!(counted, 0, "{row}");
    }
    runner.assert_exact(&[
        "bos.osw.innerflush.after|UTF-8|emoji",
        // A `StringWriter` is not closed by what wraps it.
        "sw.pw.innerwrite|UTF-8|bmp",
        // A `PrintWriter` over `Files.newOutputStream`'s stream, flushed before the stream closes.
        "file.nio.pw.flush.close|UTF-16|bmp",
    ]);
    // An inner writer closed on its own under an outer one that holds text (or is used again),
    // and an inner flush under an outer writer that holds text: the outer buffer is not the
    // inner one's.
    runner.assert_counted(&[
        "bos.osw.outerafterinner|UTF-8|bmp",
        "file.bw.fw.innerflush|UTF-8|bmp",
        // The stream closed under a `PrintWriter` that still holds its text: the file is empty.
        "file.nio.pw.noflush.close|UTF-8|bmp",
    ]);
}

#[test]
fn a_file_a_writer_has_spilled_into_is_counted_for_its_length() {
    let mut runner = Runner::new("utf16-writer-bom-spill");
    runner.assert_counted(&[
        "file.fw.length.big|UTF-8|bmp",
        "file.bw.length.big|UTF-8|bmp",
        "file.pw.length.big|UTF-16|bmp",
    ]);
    runner.assert_exact(&[
        "file.fw.length.small|UTF-8|bmp",
        "file.fw.length.small|UTF-16|emoji",
        // `Files.lines` and `readAllLines` end a line at its terminator and start no empty one.
        "file.fw.lines.unflushed|UTF-8|bmp",
        "file.empty.lines|UTF-8|bmp",
        "file.lines.shapes|UTF-8|bmp",
    ]);
}

#[test]
fn lone_surrogates_that_reach_a_writer_through_strings_are_counted() {
    let mut runner = Runner::new("utf16-writer-bom-lone");
    runner.assert_counted(&[
        "bos.osw.valueof.lone|UTF-8|lone",
        "bos.osw.substring.lone|UTF-8|lone",
        "bos.ps.printobj.lone|UTF-8|lone",
        "bos.ps.printf.lone|UTF-16|lone",
        "bos.pw.valueof.lone|ISO-8859-1|lone",
        "file.bw.valueof.lone|UTF-16LE|lone",
        "bos.osw.builder.lone|UTF-8|lone",
        "bos.osw.newstring.lone|UTF-16|lone",
        "bos.osw.chartostring.lone|US-ASCII|lone",
        "bos.osw.concat.lone|UTF-8|lone",
        "bos.osw.array.lone|UTF-16LE|lone",
        "file.pw.printobj.lone|UTF-8|lone",
    ]);
}

#[test]
fn null_and_unknown_charsets_and_a_null_text_throw_or_are_counted() {
    let mut runner = Runner::new("utf16-writer-bom-arguments");
    runner.assert_exact(&[
        "bos.osw.nullname|UTF-8|bmp",
        "bos.osw.nullcs|UTF-8|bmp",
        "bos.ps.nullname|UTF-16|emoji",
        "bos.ps.nullcs|UTF-16|emoji",
        "bos.osw.nullwrite|UTF-8|bmp",
        "bos.bw.nullwrite|UTF-16|bmp",
        "bos.pw.nullwrite|UTF-8|emoji",
        // A closed encoder has no name.
        "bos.osw.getencoding.closed|UTF-16|bmp",
    ]);
    // A name the runtime cannot say is supported or not, and `PrintStream(String)`, which
    // truncates the file it opens.
    runner.assert_counted(&[
        "file.pw.badname|UTF-8|bmp",
        "file.ps.badname|UTF-8|bmp",
        "bos.osw.badname|UTF-8|bmp",
        "file.ps.string.truncate|UTF-8|bmp",
        "bos.osw.getencoding|UTF-8|bmp",
    ]);
}

#[test]
fn a_print_stream_over_a_file_publishes_each_print_without_encoding_the_whole_text_again() {
    let mut runner = Runner::new("utf16-writer-bom-print-loop");
    // 700 `println`s, the file's length and checksum read after the loop and after the close:
    // the byte-order mark once, then each print's own bytes.
    runner.assert_exact(&[
        "file.ps.loop|UTF-8|bmp",
        "file.ps.loop|UTF-16|bmp",
        "file.ps.loop|UTF-16LE|emoji",
    ]);
}
