# Writer bytes fixture (UTF-16 byte-order mark and the writer family)

Oracle for `tests/fixture_utf16_writer_bom.rs`: the bytes a writer puts into a sink, for every
charset the runtime encodes (`UTF-8`, `UTF-16`, `UTF-16BE`, `UTF-16LE`, `US-ASCII`,
`ISO-8859-1`), over a `ByteArrayOutputStream` and over a file, through `OutputStreamWriter`
(by `Charset` and by name), `BufferedWriter`, `PrintWriter`, `PrintStream`,
`Files.newBufferedWriter`, `Files.writeString`, `FileWriter` and `String.getBytes`, with ASCII,
non-ASCII BMP (`é中`), supplementary (`😀`), lone-surrogate and empty text; several writes, the
`write(int)`, `write(char[])`, `write(String, off, len)` and `append` shapes, flush without
close, close twice, writes after close, unflushed reads, two writers over one stream, raw bytes
written around the writers, and `toByteArray`, `size`, `toString` of the stream.

The second block of rows (`REVIEW_ROUTES` in the probe, from row 1131) holds what review of the first
version found wrong: autoFlush, `checkError` and `File.length` over a file, appends (`Files.writeString`
with `APPEND`, `FileWriter(file, append)` and `FileWriter(file, charset, append)`, mixed charsets, a
file that held bytes already), writers over streams the runtime does not model (`BufferedOutputStream`,
`DataOutputStream`, `FilterOutputStream`, `GZIPOutputStream`, an anonymous `OutputStream`), a stream or
writer closed through the writer that wraps it (and the other way round), `Files.lines` and
`readAllLines` over empty text and text ending in a terminator, a `PrintStream` printing 700 lines to a
file, lone surrogates reaching a writer through `String.valueOf(char)`, `substring`, `print(Object)` and
`printf`, and null or unknown charsets and a null text.

`java25.txt` is the unedited output of `demo.Probe` on JDK 25, one `route|charset|text=result`
line per row (`-` is no bytes). Run it in an empty directory: the file routes create and delete
`u1-N.bin` there. Generated on the build machine (Linux x86_64), from a clean copy of this folder:

```sh
J=/usr/lib/jvm/java-25-openjdk/bin
mkdir -p scratch && cd scratch
"$J/javac" --release 21 -d . ../demo/Probe.java
"$J/java" -XX:ActiveProcessorCount=1 -Xmx512m -cp . demo.Probe > java25.txt
```

Java version: `openjdk 25.0.5.1 2026-11-17`, `OpenJDK 64-Bit Server VM (build 25.0.5.1, mixed mode,
sharing)`. No jar is involved. Two runs give the same bytes.

`answered.txt` is the list of rows the runtime answers; the test holds each of them to the exact
`java25.txt` line, and every other row to being counted as an unknown host call.

What stays counted, and why (each is a row of `java25.txt` the runtime does not answer):

- a character the charset cannot encode (`US-ASCII`/`ISO-8859-1` with `é中`, `😀`): Java writes
  `?`; the model does not make the replacement;
- a lone surrogate, in a literal, through `write(int)`, `append(char)` or a range that cuts a pair,
  and through `String.valueOf(char)`, `substring`, `StringBuilder`, `new String(char[])`,
  `Character.toString`, `print(Object)` or `printf` (18 rows of the oracle; the String model counts
  each of them already). The model's text cannot hold a lone surrogate and holds U+FFFD instead, so
  every text with a U+FFFD that reaches a writer is counted too, a genuine U+FFFD with it (the
  runtime cannot tell the two apart);
- a read of a `ByteArrayOutputStream` while a writer over it holds text back (no flush or close
  since the last write), more than 2000 units held back (the encoder spills at 8192 bytes), a
  second writer over the same stream (its own buffer, its own byte-order mark), raw `write(int)`
  or `write(byte[])` to the stream or its `PrintStream`, `reset`, `writeTo`, `toString(charset)`,
  and `toString()` of UTF-16 or non-ASCII bytes;
- a charset the model does not encode (`windows-1252`, `UTF-32`);
- a write or flush after close on a `PrintWriter` or `PrintStream` (the error becomes
  `checkError`), and a write whose range is outside the string.
- a writer or stream over a class the runtime does not model as a link of a writer chain
  (`BufferedOutputStream`, `DataOutputStream`, `FilterOutputStream`, `GZIPOutputStream`, a program's own
  `OutputStream` or `Writer`): counted at the constructor, as is `PrintStream(String|File)`, which opens
  and truncates a file itself;
- a null charset argument other than the two the oracle shows (`OutputStreamWriter` and
  `PrintStream(OutputStream, ...)`, which throw the `NullPointerException` named `charset` or
  `charsetName`), a charset name the runtime cannot say is supported (Java throws
  `UnsupportedEncodingException` for `nope`), `getEncoding()` of an open writer, `write((String) null)`
  on a `StringWriter` (Java appends `null`) or with `off`/`len`;
- a flush, `checkError` or close of a writer (also of the stream `Files.newOutputStream` opened) that
  another writer above it wraps while that one holds text back (the outer buffer is not the inner
  one's), a write, flush or print on a writer whose inner
  writer or stream was closed on its own, a `File.length()` of a file a writer has held more than 2000
  units for, a second writer opened for appending while another is still open over the same file, and
  `Files.newBufferedWriter` or `newOutputStream` with options other than the default truncating ones
  (`open_options.rs` counts those).

Answered where it was silently wrong, by the review's findings, each with oracle rows over four charsets
and `bmp`/`emoji` text: autoFlush and `checkError` publish a `PrintWriter`'s text to its file; an
appending writer or `Files.writeString(..., APPEND)` encodes its text alone after the file's bytes (a
UTF-16 one writes its byte-order mark again, and the file's earlier bytes keep their charset);
`FileWriter(file, charset, append)` honours `append`; a writer opened without appending starts with
UTF-8 whatever an earlier writer of the file used; closing a writer closes what it wraps; `getEncoding()`
of a closed writer is `null`; `write((String) null)` throws the `NullPointerException` of
`OutputStreamWriter`, `BufferedWriter`, `FileWriter` and `PrintWriter`; `Files.lines` and
`readAllLines` split lines as `BufferedReader` does; a `PrintStream` over a file encodes only what a
print added.
