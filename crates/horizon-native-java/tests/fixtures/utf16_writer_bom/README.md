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
- a lone surrogate, in a literal, through `write(int)`, `append(char)` or a range that cuts a pair:
  the model's text cannot hold it;
- a read of a `ByteArrayOutputStream` while a writer over it holds text back (no flush or close
  since the last write), more than 2000 units held back (the encoder spills at 8192 bytes), a
  second writer over the same stream (its own buffer, its own byte-order mark), raw `write(int)`
  or `write(byte[])` to the stream or its `PrintStream`, `reset`, `writeTo`, `toString(charset)`,
  and `toString()` of UTF-16 or non-ASCII bytes;
- a charset the model does not encode (`windows-1252`, `UTF-32`);
- a write or flush after close on a `PrintWriter` or `PrintStream` (the error becomes
  `checkError`), and a write whose range is outside the string.
