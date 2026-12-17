package demo;

import java.io.BufferedOutputStream;
import java.io.BufferedReader;
import java.io.FileInputStream;
import java.io.FileReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.StringReader;
import java.io.StringWriter;
import java.util.Arrays;
import java.util.List;
import java.util.TreeSet;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.FilterOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileWriter;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.PrintStream;
import java.io.PrintWriter;
import java.io.Writer;
import java.io.BufferedWriter;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/**
 * Bytes a writer puts into a sink, for every charset the model encodes and every route a mod
 * reaches them by. One row = one route, one charset, one text; each row is hex of the sink bytes
 * (or of the decoded chars for the toString routes), or "EXC class: message". Run in an empty
 * directory: the file routes write and delete `u1-N.bin` there.
 */
public final class Probe {
    static final String[] CHARSETS = {"UTF-8", "UTF-16", "UTF-16BE", "UTF-16LE", "US-ASCII", "ISO-8859-1"};
    static final String[] TEXTS = {"ascii", "bmp", "emoji", "empty"};
    static final String[] SHORT_TEXTS = {"bmp", "emoji"};
    static final String[] SHAPE_CHARSETS = {"UTF-8", "UTF-16", "UTF-16LE", "US-ASCII"};
    /** A lone surrogate cannot be held as text: these routes only show it stays counted. */
    static final String[] LONE_ROUTES = {
        "bos.osw.cs", "bos.ps.cs", "bos.pw.cs", "bos.osw.int", "bos.osw.chars", "file.osw.nio.cs",
        "str.getbytes.cs",
    };

    /** Routes run over every charset and every text. */
    static final String[] ROUTES = {
        "bos.osw.cs", "bos.osw.name", "bos.osw.flush", "bos.osw.unflushed", "bos.buf", "bos.pw.osw",
        "bos.pw.cs", "bos.ps.cs", "bos.ps.name", "bos.tostring.cs", "bos.tostring.name", "bos.tostring",
        "bos.size", "bos.size.unflushed", "bos.bytes.tostring", "str.getbytes.cs", "str.getbytes.name",
        "file.osw.nio.cs", "file.osw.fos.cs", "file.osw.name", "file.bw.nio", "file.writestring",
        "file.filewriter", "file.pw.file.cs", "file.pw.name", "file.ps.fos", "file.osw.flush",
        "file.osw.unflushed",
    };
    /** Routes about write shapes and lifetimes: bmp and emoji only. */
    static final String[] SHAPE_ROUTES = {
        "bos.osw.multi", "bos.osw.int", "bos.osw.chars", "bos.osw.range", "bos.osw.append",
        "bos.osw.closetwice", "bos.osw.writeafterclose", "bos.ps.println", "bos.ps.writebytes",
        "bos.osw.reuse", "bos.osw.twowriters", "bos.pw.println",
        "file.osw.multi", "file.osw.append", "file.osw.twowriters", "file.osw.truncate",
        "bos.raw.int", "bos.raw.bytes", "bos.raw.range", "bos.raw.mixed", "bos.raw.afterclose",
        "bos.osw.intbig", "bos.osw.chars.split", "bos.osw.append.chars", "bos.osw.range.bad",
        "bos.pw.kinds", "bos.ps.kinds", "bos.pw.printf", "bos.pw.buf", "bos.osw.flushafterclose",
        "bos.pw.afterclose", "bos.ps.afterclose", "bos.osw.innerflush", "bos.osw.big",
        "bos.default.osw", "bos.default.pw", "bos.default.ps", "str.getbytes.default",
        "file.ps.unflushed", "file.osw.big", "sw.close.write",
        "bos.osw.name.lower", "bos.osw.name.alias", "bos.osw.other.name",
        "bos.osw.utf32", "bos.pw.noflush", "bos.pw.checkerror", "bos.buf.flush", "sw.append",
        "sw.pw.kinds", "bos.osw.bigclose", "file.osw.bigclose",
    };

    /**
     * Routes found by review: autoFlush and checkError over a file, appends (the byte-order mark
     * is written once per writer opened), the charset of an append, streams other than the
     * modelled ones under a writer, a stream closed through the writer that wraps it, spilled
     * and held text read through File.length, and arguments that must throw. bmp and emoji only.
     */
    static final String[] REVIEW_ROUTES = {
        "file.pw.autoflush.fos", "file.pw.autoflush.fw", "file.pw.printf.autoflush",
        "file.pw.checkerror", "file.pw.noautoflush",
        "file.ws.append.twice", "file.ws.append.u8", "file.ws.append.cs.after.u8",
        "file.fw.append.default", "file.fw.cs.append.twice", "file.fw.cs.append.pre",
        "file.fw.cs.append.str", "file.bw.nio.append.twice", "file.fw.cs.append.false",
        "file.bw.bos.fos", "file.dos.osw", "file.pw.bos", "bos.filter.osw", "bos.gzip.osw",
        "bos.anon.osw", "file.bw.bos.close", "file.ps.bos",
        "bos.osw.innerwrite", "bos.osw.innerflush.after", "file.fw.innerwrite",
        "file.osw.fosclose", "file.pw.innerwrite", "bos.osw.outerafterinner", "sw.pw.innerwrite",
        "file.fw.length.big", "file.bw.length.big", "file.pw.length.big", "file.fw.length.small",
        "file.fw.lines.unflushed", "file.bw.fw.innerflush", "file.empty.lines",
        "bos.osw.nullname", "bos.osw.nullcs", "bos.ps.nullname", "bos.ps.nullcs",
        "file.pw.badname", "file.ps.badname", "bos.osw.badname", "bos.osw.nullwrite",
        "bos.bw.nullwrite", "bos.pw.nullwrite", "file.ps.string.truncate",
        "bos.osw.getencoding.closed", "bos.osw.getencoding", "file.ps.loop",
        "file.nio.pw.noflush.close", "file.nio.pw.flush.close", "file.lines.shapes", "file.bw.nio.write.create", "file.bw.nio.create.truncate",
    };
    /** Lone surrogates that reach a writer through String methods, not a literal. */
    static final String[] REVIEW_LONE_ROUTES = {
        "bos.osw.valueof.lone", "bos.osw.substring.lone", "bos.ps.printobj.lone",
        "bos.ps.printf.lone", "bos.pw.valueof.lone", "file.bw.valueof.lone",
        "bos.osw.builder.lone", "bos.osw.newstring.lone", "bos.osw.chartostring.lone",
        "bos.osw.concat.lone", "bos.osw.array.lone", "file.pw.printobj.lone",
    };

    /**
     * Routes found by the second review of the writer family, over every charset and every text:
     * `Files.write(path, lines)`, and the readers that decode a file's bytes in a charset.
     */
    static final String[] FIX_FULL_ROUTES = {
        "lines.write.cs", "lines.write.set", "lines.write.sb", "rd.isr.fis", "rd.isr.name",
        "rd.filereader", "rd.lines.cs", "rd.readalllines.cs", "rd.readstring.cs", "rd.newbr.cs",
    };
    /** Raw bytes, as a reader decodes them in every charset; the text key is `raw`. */
    static final String[] FIX_CHARSET_ROUTES = {
        "rd.raw.even", "rd.raw.odd", "rd.raw.bebom", "rd.raw.lebom", "rd.raw.pair", "rd.raw.lonehigh",
        "rd.raw.even.fr", "rd.raw.empty", "rd.raw.bomonly",
    };
    /**
     * Routes found by the second review: raw bytes and writers over one stream, two writers over
     * one stream or one file, a file deleted or moved under a writer, files that cannot be opened,
     * null and invalid arguments, `Files.write(path, lines)` shapes.
     */
    static final String[] FIX_ROUTES = {
        "lines.write.default", "lines.write.readback", "lines.write.truncate", "lines.write.emptylist",
        "lines.write.emptyline", "lines.write.append", "lines.write.null", "lines.write.array",
        "fos.bom.osw", "nio.bom.osw", "fos.byte.osw", "fos.bytes.osw", "fos.osw.then.byte",
        "nio.osw.then.byte", "fos.pw.then.byte", "fos.pw.osw.then.byte", "fos.osw.unflushed.bytes",
        "fos.two.osw.bom", "fos.two.osw.order", "fos.two.ps", "nio.two.osw", "fos.two.pw",
        "fos.ps.osw.mix", "fos.osw.single", "fos.raw.only", "fos.two.osw.closeorder",
        "del.fw.flush", "del.fw.empty", "del.pw.nio", "del.fos", "move.fw", "del.after.close",
        "del.bw.nio", "del.nio.is.open",
        "open.fw.noparent.string", "open.fw.noparent.file", "open.pw.noparent.string",
        "open.pw.noparent.file", "open.fos.noparent.file", "open.fos.noparent.string",
        "open.nio.bw.noparent", "open.nio.ws.noparent", "open.nio.wbytes.noparent",
        "open.nio.os.noparent", "open.nio.wlines.noparent", "open.fw.dir", "open.pw.dir",
        "open.fos.dir", "open.nio.bw.dir", "open.fw.mkdirs.ok",
        "null.osw", "null.osw.cs", "null.pw.os", "null.pw.writer", "null.ps", "null.ps.cs",
        "null.fw.string", "null.fw.file", "null.pw.string", "null.pw.file", "null.fos.file",
        "null.bw", "null.bw.size", "bw.size0", "bw.sizeneg", "br.size0", "br.sizeneg", "bw.size1",
        "br.size1",
        "fw.two.trunc", "fw.two.offset", "fw.two.pw", "fw.one.ok",
        "tmp.ws.ok", "tmp.fw.ok", "tmp.write.ok", "tmp.fos.ok", "tmp.deep.noparent",
        "null.osw.name", "null.pw.os.flag", "null.pw.writer.flag", "null.ps.flag", "null.ps.name",
        "null.fw.string.append", "null.fos.string", "bw.null.size0", "br.null.size0",
        "null.pw.string.cs", "open.fw.abs.dir", "open.fos.abs.dir", "open.pw.abs.dir",
        "open.fw.abs.noparent", "open.fos.abs.noparent", "open.fos.abs.noparent.file",
        "open.pw.abs.noparent", "open.fw.fileparent", "open.fw.root", "open.nio.ws.dir",
    };

    static int files;

    static String text(String key) {
        switch (key) {
            case "ascii": return "A";
            case "bmp": return "é中";
            case "emoji": return "😀";
            case "lone": return "\ud800";
            default: return "";
        }
    }

    static Charset cs(String name) {
        switch (name) {
            case "UTF-8": return StandardCharsets.UTF_8;
            case "UTF-16": return StandardCharsets.UTF_16;
            case "UTF-16BE": return StandardCharsets.UTF_16BE;
            case "UTF-16LE": return StandardCharsets.UTF_16LE;
            case "US-ASCII": return StandardCharsets.US_ASCII;
            default: return StandardCharsets.ISO_8859_1;
        }
    }

    static String hex(byte[] bytes) {
        String digits = "0123456789abcdef";
        StringBuilder out = new StringBuilder();
        for (byte value : bytes) {
            out.append(digits.charAt((value >> 4) & 15)).append(digits.charAt(value & 15));
        }
        return out.length() == 0 ? "-" : out.toString();
    }

    static String units(String value) {
        String digits = "0123456789abcdef";
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < value.length(); i++) {
            char unit = value.charAt(i);
            out.append(digits.charAt((unit >> 12) & 15)).append(digits.charAt((unit >> 8) & 15))
                .append(digits.charAt((unit >> 4) & 15)).append(digits.charAt(unit & 15)).append(' ');
        }
        return out.length() == 0 ? "-" : out.toString().trim();
    }

    static String units(char[] chars, int length) {
        String digits = "0123456789abcdef";
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < length; i++) {
            char unit = chars[i];
            out.append(digits.charAt((unit >> 12) & 15)).append(digits.charAt((unit >> 8) & 15))
                .append(digits.charAt((unit >> 4) & 15)).append(digits.charAt(unit & 15)).append(' ');
        }
        return out.length() == 0 ? "-" : out.toString().trim();
    }

    static int sum(byte[] bytes) {
        int result = 1;
        for (byte value : bytes) {
            result = 31 * result + value;
        }
        return result;
    }

    static Path path() {
        return Path.of("u1-" + (files++) + ".bin");
    }

    static String fileHex(Path path) throws Exception {
        String result = hex(Files.readAllBytes(path));
        Files.deleteIfExists(path);
        return result;
    }

    public static int count() {
        return plan().length;
    }

    static String[] plan;

    static String[] plan() {
        if (plan != null) {
            return plan;
        }
        String[] rows = new String[ROUTES.length * CHARSETS.length * TEXTS.length
            + SHAPE_ROUTES.length * SHAPE_CHARSETS.length * SHORT_TEXTS.length
            + LONE_ROUTES.length * CHARSETS.length
            + REVIEW_ROUTES.length * SHAPE_CHARSETS.length * SHORT_TEXTS.length
            + REVIEW_LONE_ROUTES.length * CHARSETS.length
            + FIX_FULL_ROUTES.length * CHARSETS.length * TEXTS.length
            + FIX_CHARSET_ROUTES.length * CHARSETS.length
            + FIX_ROUTES.length * SHAPE_CHARSETS.length * SHORT_TEXTS.length];
        int next = 0;
        for (String route : ROUTES) {
            for (String c : CHARSETS) {
                for (String t : TEXTS) {
                    rows[next++] = route + "|" + c + "|" + t;
                }
            }
        }
        for (String route : SHAPE_ROUTES) {
            for (String c : SHAPE_CHARSETS) {
                for (String t : SHORT_TEXTS) {
                    rows[next++] = route + "|" + c + "|" + t;
                }
            }
        }
        for (String route : LONE_ROUTES) {
            for (String c : CHARSETS) {
                rows[next++] = route + "|" + c + "|lone";
            }
        }
        for (String route : REVIEW_ROUTES) {
            for (String c : SHAPE_CHARSETS) {
                for (String t : SHORT_TEXTS) {
                    rows[next++] = route + "|" + c + "|" + t;
                }
            }
        }
        for (String route : REVIEW_LONE_ROUTES) {
            for (String c : CHARSETS) {
                rows[next++] = route + "|" + c + "|lone";
            }
        }
        for (String route : FIX_FULL_ROUTES) {
            for (String c : CHARSETS) {
                for (String t : TEXTS) {
                    rows[next++] = route + "|" + c + "|" + t;
                }
            }
        }
        for (String route : FIX_CHARSET_ROUTES) {
            for (String c : CHARSETS) {
                rows[next++] = route + "|" + c + "|raw";
            }
        }
        for (String route : FIX_ROUTES) {
            for (String c : SHAPE_CHARSETS) {
                for (String t : SHORT_TEXTS) {
                    rows[next++] = route + "|" + c + "|" + t;
                }
            }
        }
        plan = rows;
        return rows;
    }

    public static String name(int index) {
        return plan()[index];
    }

    public static String row(int index) {
        String key = plan()[index];
        String[] part = key.split("\\|");
        String result;
        int firstFile = files;
        try {
            result = exec(part[0], part[1], text(part[2]));
        } catch (Throwable error) {
            result = "EXC " + error.getClass().getName() + ": " + error.getMessage();
        }
        for (int i = firstFile; i < files; i++) {
            try {
                Files.deleteIfExists(Path.of("u1-" + i + ".bin"));
            } catch (java.io.IOException error) {
                result = result + " (cleanup failed)";
            }
        }
        return key + "=" + result;
    }

    public static String run() {
        StringBuilder out = new StringBuilder();
        int total = count();
        for (int i = 0; i < total; i++) {
            out.append(row(i)).append('\n');
        }
        return out.toString();
    }

    public static void main(String[] args) {
        System.out.print(run());
    }

    static String exc(Throwable error) {
        return "EXC " + error.getClass().getName() + ": " + error.getMessage();
    }

    /** The class only, for exceptions whose message is the operating system's, in its locale. */
    static String excClass(Throwable error) {
        return "EXC " + error.getClass().getName();
    }

    static String state(Path path) throws IOException {
        return Files.exists(path) ? hex(Files.readAllBytes(path)) : "absent";
    }

    static String deleted(Path path) throws IOException {
        return " " + Files.deleteIfExists(path);
    }

    static String close(Writer writer) {
        try {
            writer.close();
            return "";
        } catch (Throwable error) {
            return " close:" + error.getClass().getName() + ":" + error.getMessage();
        }
    }

    static String close(OutputStream stream) {
        try {
            stream.close();
            return "";
        } catch (Throwable error) {
            return " close:" + error.getClass().getName() + ":" + error.getMessage();
        }
    }

    interface Opening {
        Object open() throws Exception;
    }

    /** What opening does: "no exception" (and the file it left, if any) or the exception. */
    static String open(Opening opening) throws Exception {
        return open("u1-nodir-zz/x", opening);
    }

    static String open(String probed, Opening opening) throws Exception {
        Object opened;
        try {
            opened = opening.open();
        } catch (java.io.FileNotFoundException | java.nio.file.FileSystemException error) {
            String text = error instanceof java.nio.file.NoSuchFileException
                ? exc(error) : excClass(error);
            return text + " " + (Files.exists(Path.of(probed)) ? "exists" : "absent");
        } catch (Exception error) {
            return exc(error);
        }
        if (opened instanceof Writer) {
            ((Writer) opened).close();
        } else if (opened instanceof OutputStream) {
            ((OutputStream) opened).close();
        }
        boolean left = Files.exists(Path.of(probed));
        Files.deleteIfExists(Path.of(probed));
        return "no exception " + (left ? "exists" : "absent");
    }

    static String readAll(Reader reader) throws IOException {
        char[] chars = new char[200];
        int length = 0;
        int next;
        // Bounded: a reader the runtime counts answers 0 for ever.
        while (length < chars.length && (next = reader.read()) >= 0) {
            chars[length++] = (char) next;
        }
        return units(chars, length);
    }

    static String readRaw(byte[] bytes, String c, boolean fileReader) throws Exception {
        Path path = path();
        Files.write(path, bytes);
        try (BufferedReader reader = new BufferedReader(fileReader
                ? new FileReader(path.toFile(), cs(c))
                : new InputStreamReader(new FileInputStream(path.toFile()), cs(c)))) {
            return readAll(reader);
        } catch (Exception error) {
            return exc(error);
        }
    }

    static String exec(String route, String c, String t) throws Exception {
        switch (route) {
            case "bos.osw.cs": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                Writer writer = new OutputStreamWriter(bytes, cs(c));
                writer.write(t);
                writer.close();
                return hex(bytes.toByteArray());
            }
            case "bos.osw.name": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                Writer writer = new OutputStreamWriter(bytes, c);
                writer.write(t);
                writer.close();
                return hex(bytes.toByteArray());
            }
            case "bos.osw.flush": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                Writer writer = new OutputStreamWriter(bytes, cs(c));
                writer.write(t);
                writer.flush();
                return hex(bytes.toByteArray());
            }
            case "bos.osw.unflushed": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                Writer writer = new OutputStreamWriter(bytes, cs(c));
                writer.write(t);
                return hex(bytes.toByteArray());
            }
            case "bos.buf": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                Writer writer = new BufferedWriter(new OutputStreamWriter(bytes, cs(c)));
                writer.write(t);
                writer.close();
                return hex(bytes.toByteArray());
            }
            case "bos.pw.osw": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                PrintWriter writer = new PrintWriter(new OutputStreamWriter(bytes, cs(c)));
                writer.print(t);
                writer.close();
                return hex(bytes.toByteArray());
            }
            case "bos.pw.cs": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                PrintWriter writer = new PrintWriter(bytes, false, cs(c));
                writer.print(t);
                writer.close();
                return hex(bytes.toByteArray());
            }
            case "bos.pw.println": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                PrintWriter writer = new PrintWriter(bytes, true, cs(c));
                writer.println(t);
                return hex(bytes.toByteArray());
            }
            case "bos.ps.cs": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                PrintStream stream = new PrintStream(bytes, true, cs(c));
                stream.print(t);
                stream.flush();
                return hex(bytes.toByteArray());
            }
            case "bos.ps.name": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                PrintStream stream = new PrintStream(bytes, true, c);
                stream.print(t);
                stream.flush();
                return hex(bytes.toByteArray());
            }
            case "bos.ps.println": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                PrintStream stream = new PrintStream(bytes, true, cs(c));
                stream.println(t);
                stream.println(t);
                return hex(bytes.toByteArray());
            }
            case "bos.ps.writebytes": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                PrintStream stream = new PrintStream(bytes, true, cs(c));
                stream.print(t);
                stream.write(0x41);
                stream.print(t);
                stream.flush();
                return hex(bytes.toByteArray());
            }
            case "bos.tostring.cs": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                Writer writer = new OutputStreamWriter(bytes, cs(c));
                writer.write(t);
                writer.close();
                return units(bytes.toString(cs(c)));
            }
            case "bos.tostring.name": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                Writer writer = new OutputStreamWriter(bytes, c);
                writer.write(t);
                writer.close();
                return units(bytes.toString(c));
            }
            case "bos.tostring": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                Writer writer = new OutputStreamWriter(bytes, cs(c));
                writer.write(t);
                writer.close();
                return units(bytes.toString());
            }
            case "bos.size": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                Writer writer = new OutputStreamWriter(bytes, cs(c));
                writer.write(t);
                writer.close();
                return Integer.toString(bytes.size());
            }
            case "bos.size.unflushed": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                Writer writer = new OutputStreamWriter(bytes, cs(c));
                writer.write(t);
                return Integer.toString(bytes.size());
            }
            case "bos.bytes.tostring": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                bytes.write(t.getBytes(cs(c)));
                return units(bytes.toString(cs(c))) + "/" + hex(bytes.toByteArray());
            }
            case "str.getbytes.cs":
                return hex(t.getBytes(cs(c)));
            case "str.getbytes.name":
                return hex(t.getBytes(c));
            case "bos.osw.multi": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                Writer writer = new OutputStreamWriter(bytes, cs(c));
                writer.write(t);
                writer.write(t);
                writer.write("Z");
                writer.close();
                return hex(bytes.toByteArray());
            }
            case "bos.osw.int": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                Writer writer = new OutputStreamWriter(bytes, cs(c));
                for (int i = 0; i < t.length(); i++) {
                    writer.write(t.charAt(i));
                }
                writer.write(0x41);
                writer.close();
                return hex(bytes.toByteArray());
            }
            case "bos.osw.chars": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                Writer writer = new OutputStreamWriter(bytes, cs(c));
                writer.write(t.toCharArray());
                writer.close();
                return hex(bytes.toByteArray());
            }
            case "bos.osw.range": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                Writer writer = new OutputStreamWriter(bytes, cs(c));
                writer.write("x" + t + "y", 1, t.length());
                writer.write(("x" + t + "y").toCharArray(), 1, t.length());
                writer.close();
                return hex(bytes.toByteArray());
            }
            case "bos.osw.append": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                Writer writer = new OutputStreamWriter(bytes, cs(c));
                writer.append(t).append('Z').append(t, 0, 1);
                writer.close();
                return hex(bytes.toByteArray());
            }
            case "bos.osw.closetwice": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                Writer writer = new OutputStreamWriter(bytes, cs(c));
                writer.write(t);
                writer.close();
                writer.close();
                return hex(bytes.toByteArray());
            }
            case "bos.osw.writeafterclose": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                Writer writer = new OutputStreamWriter(bytes, cs(c));
                writer.write(t);
                writer.close();
                try {
                    writer.write(t);
                } catch (java.io.IOException error) {
                    return hex(bytes.toByteArray()) + " " + error.getMessage();
                }
                return hex(bytes.toByteArray()) + " no-error";
            }
            case "bos.osw.reuse": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                Writer writer = new OutputStreamWriter(bytes, cs(c));
                writer.write(t);
                writer.flush();
                String first = hex(bytes.toByteArray());
                bytes.reset();
                writer.write(t);
                writer.flush();
                return first + " " + hex(bytes.toByteArray());
            }
            case "bos.osw.twowriters": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                Writer first = new OutputStreamWriter(bytes, cs(c));
                first.write(t);
                first.close();
                Writer second = new OutputStreamWriter(bytes, cs(c));
                second.write(t);
                second.close();
                return hex(bytes.toByteArray());
            }
            case "file.osw.nio.cs": {
                Path path = path();
                Writer writer = new OutputStreamWriter(Files.newOutputStream(path), cs(c));
                writer.write(t);
                writer.close();
                return fileHex(path);
            }
            case "file.osw.fos.cs": {
                Path path = path();
                Writer writer = new OutputStreamWriter(new FileOutputStream(path.toFile()), cs(c));
                writer.write(t);
                writer.close();
                return fileHex(path);
            }
            case "file.osw.name": {
                Path path = path();
                Writer writer = new OutputStreamWriter(Files.newOutputStream(path), c);
                writer.write(t);
                writer.close();
                return fileHex(path);
            }
            case "file.bw.nio": {
                Path path = path();
                Writer writer = Files.newBufferedWriter(path, cs(c));
                writer.write(t);
                writer.close();
                return fileHex(path);
            }
            case "file.writestring": {
                Path path = path();
                Files.writeString(path, t, cs(c));
                return fileHex(path);
            }
            case "file.filewriter": {
                Path path = path();
                Writer writer = new FileWriter(path.toFile(), cs(c));
                writer.write(t);
                writer.close();
                return fileHex(path);
            }
            case "file.pw.file.cs": {
                Path path = path();
                PrintWriter writer = new PrintWriter(path.toFile(), cs(c));
                writer.print(t);
                writer.close();
                return fileHex(path);
            }
            case "file.pw.name": {
                Path path = path();
                PrintWriter writer = new PrintWriter(path.toString(), c);
                writer.print(t);
                writer.close();
                return fileHex(path);
            }
            case "file.ps.fos": {
                Path path = path();
                PrintStream stream = new PrintStream(new FileOutputStream(path.toFile()), true, cs(c));
                stream.print(t);
                stream.close();
                return fileHex(path);
            }
            case "file.osw.flush": {
                Path path = path();
                Writer writer = new OutputStreamWriter(Files.newOutputStream(path), cs(c));
                writer.write(t);
                writer.flush();
                String result = hex(Files.readAllBytes(path));
                writer.close();
                Files.deleteIfExists(path);
                return result;
            }
            case "file.osw.unflushed": {
                Path path = path();
                Writer writer = new OutputStreamWriter(Files.newOutputStream(path), cs(c));
                writer.write(t);
                String result = hex(Files.readAllBytes(path));
                writer.close();
                Files.deleteIfExists(path);
                return result;
            }
            case "file.osw.multi": {
                Path path = path();
                Writer writer = new OutputStreamWriter(Files.newOutputStream(path), cs(c));
                writer.write(t);
                writer.write(t);
                writer.write("Z");
                writer.close();
                return fileHex(path);
            }
            case "file.osw.append": {
                Path path = path();
                Files.write(path, new byte[] {0x7e});
                Writer writer = new OutputStreamWriter(
                    Files.newOutputStream(path, StandardOpenOption.APPEND), cs(c));
                writer.write(t);
                writer.close();
                return fileHex(path);
            }
            case "file.osw.twowriters": {
                Path path = path();
                Writer first = new OutputStreamWriter(Files.newOutputStream(path), cs(c));
                first.write(t);
                first.close();
                Writer second = new OutputStreamWriter(
                    Files.newOutputStream(path, StandardOpenOption.APPEND), cs(c));
                second.write(t);
                second.close();
                return fileHex(path);
            }
            case "file.osw.truncate": {
                Path path = path();
                Files.write(path, new byte[] {0x7e, 0x7e, 0x7e, 0x7e, 0x7e, 0x7e, 0x7e, 0x7e});
                Writer writer = new OutputStreamWriter(Files.newOutputStream(path), cs(c));
                writer.write(t);
                writer.close();
                return fileHex(path);
            }
            case "bos.raw.int": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                bytes.write(0x41);
                bytes.write(0xC8);
                bytes.write(-1);
                return hex(bytes.toByteArray());
            }
            case "bos.raw.bytes": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                bytes.write(t.getBytes(cs(c)));
                return hex(bytes.toByteArray());
            }
            case "bos.raw.range": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                byte[] data = t.getBytes(cs(c));
                bytes.write(data, 0, data.length);
                bytes.writeBytes(data);
                return hex(bytes.toByteArray());
            }
            case "bos.raw.mixed": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                Writer writer = new OutputStreamWriter(bytes, cs(c));
                writer.write(t);
                writer.flush();
                bytes.write(0x41);
                writer.write(t);
                writer.flush();
                return hex(bytes.toByteArray());
            }
            case "bos.raw.afterclose": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                bytes.close();
                bytes.write(0x41);
                return hex(bytes.toByteArray());
            }
            case "bos.osw.intbig": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                Writer writer = new OutputStreamWriter(bytes, cs(c));
                writer.write(0x1F600);
                writer.write(0x10041);
                writer.close();
                return hex(bytes.toByteArray());
            }
            case "bos.osw.chars.split": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                Writer writer = new OutputStreamWriter(bytes, cs(c));
                for (int i = 0; i < t.length(); i++) {
                    writer.write(new char[] {t.charAt(i)}, 0, 1);
                }
                writer.close();
                return hex(bytes.toByteArray());
            }
            case "bos.osw.append.chars": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                Writer writer = new OutputStreamWriter(bytes, cs(c));
                for (int i = 0; i < t.length(); i++) {
                    writer.append(t.charAt(i));
                }
                writer.close();
                return hex(bytes.toByteArray());
            }
            case "bos.osw.range.bad": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                Writer writer = new OutputStreamWriter(bytes, cs(c));
                String result = "";
                try {
                    writer.write("abc", 2, 5);
                } catch (IndexOutOfBoundsException error) {
                    result = error.getClass().getName();
                }
                writer.close();
                return result + " " + hex(bytes.toByteArray());
            }
            case "bos.pw.kinds": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                PrintWriter writer = new PrintWriter(bytes, true, cs(c));
                writer.print('Z');
                writer.print(65);
                writer.print(true);
                writer.print(new char[] {'q', 'r'});
                writer.print((Object) t);
                writer.print(1.5);
                writer.print(7L);
                writer.println();
                return hex(bytes.toByteArray());
            }
            case "bos.ps.kinds": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                PrintStream stream = new PrintStream(bytes, true, cs(c));
                stream.print('Z');
                stream.print(65);
                stream.print(true);
                stream.print(new char[] {'q', 'r'});
                stream.print((Object) t);
                stream.print(1.5);
                stream.print(7L);
                stream.println();
                stream.println(new char[] {'s'});
                return hex(bytes.toByteArray());
            }
            case "bos.pw.printf": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                PrintWriter writer = new PrintWriter(bytes, true, cs(c));
                writer.printf("%s|%d%n", t, 5);
                return hex(bytes.toByteArray());
            }
            case "bos.pw.buf": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                PrintWriter writer = new PrintWriter(new BufferedWriter(new OutputStreamWriter(bytes, cs(c))));
                writer.print(t);
                writer.close();
                return hex(bytes.toByteArray());
            }
            case "bos.osw.flushafterclose": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                Writer writer = new OutputStreamWriter(bytes, cs(c));
                writer.write(t);
                writer.close();
                try {
                    writer.flush();
                } catch (java.io.IOException error) {
                    return hex(bytes.toByteArray()) + " " + error.getMessage();
                }
                return hex(bytes.toByteArray()) + " no-error";
            }
            case "bos.pw.afterclose": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                PrintWriter writer = new PrintWriter(bytes, true, cs(c));
                writer.print(t);
                writer.close();
                writer.print(t);
                return hex(bytes.toByteArray()) + " " + writer.checkError();
            }
            case "bos.ps.afterclose": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                PrintStream stream = new PrintStream(bytes, true, cs(c));
                stream.print(t);
                stream.close();
                stream.print(t);
                return hex(bytes.toByteArray()) + " " + stream.checkError();
            }
            case "bos.osw.innerflush": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                Writer inner = new OutputStreamWriter(bytes, cs(c));
                Writer outer = new BufferedWriter(inner);
                outer.write(t);
                inner.flush();
                String before = hex(bytes.toByteArray());
                outer.flush();
                return before + " " + hex(bytes.toByteArray());
            }
            case "bos.osw.big": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                Writer writer = new OutputStreamWriter(bytes, cs(c));
                StringBuilder big = new StringBuilder();
                for (int i = 0; i < 9000; i++) {
                    big.append('A');
                }
                writer.write(big.toString());
                int before = bytes.size();
                writer.close();
                return before + " " + bytes.size();
            }
            case "bos.default.osw": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                Writer writer = new OutputStreamWriter(bytes);
                writer.write(t);
                writer.close();
                return hex(bytes.toByteArray());
            }
            case "bos.default.pw": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                PrintWriter writer = new PrintWriter(bytes);
                writer.print(t);
                writer.close();
                return hex(bytes.toByteArray());
            }
            case "bos.default.ps": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                PrintStream stream = new PrintStream(bytes);
                stream.print(t);
                stream.flush();
                return hex(bytes.toByteArray());
            }
            case "str.getbytes.default":
                return hex(t.getBytes());
            case "file.ps.unflushed": {
                Path path = path();
                PrintStream stream = new PrintStream(new FileOutputStream(path.toFile()), false, cs(c));
                stream.print(t);
                String before = hex(Files.readAllBytes(path));
                stream.close();
                return before + " " + fileHex(path);
            }
            case "file.osw.big": {
                Path path = path();
                Writer writer = new OutputStreamWriter(Files.newOutputStream(path), cs(c));
                StringBuilder big = new StringBuilder();
                for (int i = 0; i < 9000; i++) {
                    big.append('A');
                }
                writer.write(big.toString());
                long before = Files.readAllBytes(path).length;
                writer.close();
                long after = Files.readAllBytes(path).length;
                Files.deleteIfExists(path);
                return before + " " + after;
            }
            case "sw.close.write": {
                java.io.StringWriter writer = new java.io.StringWriter();
                writer.write(t);
                writer.close();
                writer.write("Z");
                return units(writer.toString());
            }
            case "bos.osw.name.lower": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                Writer writer = new OutputStreamWriter(bytes, c.toLowerCase());
                writer.write(t);
                writer.close();
                return hex(bytes.toByteArray());
            }
            case "bos.osw.name.alias": {
                String alias;
                switch (c) {
                    case "UTF-8": alias = "UTF8"; break;
                    case "UTF-16": alias = "UTF_16"; break;
                    case "UTF-16BE": alias = "UTF_16BE"; break;
                    case "UTF-16LE": alias = "UTF_16LE"; break;
                    case "US-ASCII": alias = "ascii"; break;
                    default: alias = "latin1"; break;
                }
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                Writer writer = new OutputStreamWriter(bytes, alias);
                writer.write(t);
                writer.close();
                return hex(bytes.toByteArray());
            }
            case "bos.osw.other.name": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                Writer writer = new OutputStreamWriter(bytes, "windows-1252");
                writer.write(t);
                writer.close();
                return hex(bytes.toByteArray());
            }
            case "bos.osw.utf32": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                Writer writer = new OutputStreamWriter(bytes, "UTF-32");
                writer.write(t);
                writer.close();
                return hex(bytes.toByteArray());
            }
            case "bos.pw.noflush": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                PrintWriter writer = new PrintWriter(bytes, false, cs(c));
                writer.println(t);
                return hex(bytes.toByteArray());
            }
            case "bos.pw.checkerror": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                PrintWriter writer = new PrintWriter(bytes, false, cs(c));
                writer.print(t);
                boolean trouble = writer.checkError();
                return hex(bytes.toByteArray()) + " " + trouble;
            }
            case "bos.buf.flush": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(bytes, cs(c)));
                writer.write(t);
                writer.newLine();
                writer.flush();
                return hex(bytes.toByteArray());
            }
            case "sw.append": {
                java.io.StringWriter writer = new java.io.StringWriter();
                writer.append(t).append('Z').append(t, 0, t.length() > 1 ? 2 : t.length());
                return units(writer.toString());
            }
            case "sw.pw.kinds": {
                java.io.StringWriter sink = new java.io.StringWriter();
                PrintWriter writer = new PrintWriter(sink);
                writer.print('Z');
                writer.print(65);
                writer.print(new char[] {'q', 'r'});
                writer.print((Object) t);
                writer.println();
                writer.flush();
                return units(sink.toString());
            }
            case "bos.osw.bigclose": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                Writer writer = new OutputStreamWriter(bytes, cs(c));
                for (int i = 0; i < 90; i++) {
                    writer.write("AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA");
                }
                writer.close();
                return Integer.toString(bytes.size());
            }
            case "file.osw.bigclose": {
                Path path = path();
                Writer writer = new OutputStreamWriter(Files.newOutputStream(path), cs(c));
                for (int i = 0; i < 90; i++) {
                    writer.write("AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA");
                }
                writer.close();
                long size = Files.readAllBytes(path).length;
                Files.deleteIfExists(path);
                return Long.toString(size);
            }
            case "file.pw.autoflush.fos": {
                Path path = path();
                PrintWriter writer = new PrintWriter(new FileOutputStream(path.toFile()), true, cs(c));
                writer.println(t);
                String before = hex(Files.readAllBytes(path)) + " " + path.toFile().length();
                writer.close();
                return before + " " + fileHex(path);
            }
            case "file.pw.autoflush.fw": {
                Path path = path();
                PrintWriter writer = new PrintWriter(new FileWriter(path.toFile(), cs(c)), true);
                writer.println(t);
                String before = hex(Files.readAllBytes(path)) + " " + Files.readAllBytes(path).length;
                writer.close();
                return before + " " + fileHex(path);
            }
            case "file.pw.printf.autoflush": {
                Path path = path();
                PrintWriter writer = new PrintWriter(new FileWriter(path.toFile(), cs(c)), true);
                writer.printf("%s", t);
                String before = hex(Files.readAllBytes(path));
                writer.close();
                return before + " " + fileHex(path);
            }
            case "file.pw.checkerror": {
                Path path = path();
                PrintWriter writer = new PrintWriter(path.toFile(), cs(c));
                writer.print(t);
                boolean error = writer.checkError();
                String before = hex(Files.readAllBytes(path)) + " " + error;
                writer.close();
                return before + " " + fileHex(path);
            }
            case "file.pw.noautoflush": {
                Path path = path();
                PrintWriter writer = new PrintWriter(new FileWriter(path.toFile(), cs(c)), false);
                writer.println(t);
                String before = hex(Files.readAllBytes(path)) + " " + path.toFile().length();
                writer.close();
                return before + " " + fileHex(path);
            }
            case "file.ws.append.twice": {
                Path path = path();
                Files.writeString(path, t, cs(c), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                Files.writeString(path, t, cs(c), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                return path.toFile().length() + " " + fileHex(path);
            }
            case "file.ws.append.u8": {
                Path path = path();
                Files.writeString(path, t, cs(c));
                Files.writeString(path, "é", StandardOpenOption.APPEND);
                return fileHex(path);
            }
            case "file.ws.append.cs.after.u8": {
                Path path = path();
                Files.writeString(path, "é");
                Files.writeString(path, t, cs(c), StandardOpenOption.APPEND);
                return fileHex(path);
            }
            case "file.fw.append.default": {
                Path path = path();
                Writer first = new FileWriter(path.toFile(), cs(c));
                first.write(t);
                first.close();
                Writer second = new FileWriter(path.toFile(), true);
                second.write("é");
                second.close();
                return fileHex(path);
            }
            case "file.fw.cs.append.twice": {
                Path path = path();
                Writer first = new FileWriter(path.toFile(), cs(c), true);
                first.write(t);
                first.close();
                Writer second = new FileWriter(path.toFile(), cs(c), true);
                second.write(t);
                second.close();
                return path.toFile().length() + " " + fileHex(path);
            }
            case "file.fw.cs.append.pre": {
                Path path = path();
                Files.write(path, new byte[] {0x41});
                Writer writer = new FileWriter(path.toFile(), cs(c), true);
                writer.write(t);
                writer.close();
                return path.toFile().length() + " " + fileHex(path);
            }
            case "file.fw.cs.append.str": {
                Path path = path();
                Writer first = new FileWriter(path.toString(), cs(c), true);
                first.write(t);
                first.close();
                Writer second = new FileWriter(path.toString(), cs(c), true);
                second.write("Z");
                second.close();
                return fileHex(path);
            }
            case "file.bw.nio.append.twice": {
                Path path = path();
                Writer first = Files.newBufferedWriter(path, cs(c), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                first.write(t);
                first.close();
                Writer second = Files.newBufferedWriter(path, cs(c), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                second.write(t);
                second.close();
                return fileHex(path);
            }
            case "file.fw.cs.append.false": {
                Path path = path();
                Files.write(path, new byte[] {0x41});
                Writer writer = new FileWriter(path.toFile(), cs(c), false);
                writer.write(t);
                writer.close();
                return fileHex(path);
            }
            case "file.bw.bos.fos": {
                Path path = path();
                Writer writer = new BufferedWriter(new OutputStreamWriter(
                    new BufferedOutputStream(new FileOutputStream(path.toFile())), cs(c)));
                writer.write(t);
                writer.close();
                return path.toFile().length() + " " + fileHex(path);
            }
            case "file.dos.osw": {
                Path path = path();
                Writer writer = new OutputStreamWriter(
                    new DataOutputStream(new FileOutputStream(path.toFile())), cs(c));
                writer.write(t);
                writer.close();
                return fileHex(path);
            }
            case "file.pw.bos": {
                Path path = path();
                PrintWriter writer = new PrintWriter(
                    new BufferedOutputStream(new FileOutputStream(path.toFile())), false, cs(c));
                writer.print(t);
                writer.close();
                return fileHex(path);
            }
            case "bos.filter.osw": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                Writer writer = new OutputStreamWriter(new FilterOutputStream(bytes), cs(c));
                writer.write(t);
                writer.flush();
                return hex(bytes.toByteArray()) + " " + bytes.size();
            }
            case "bos.gzip.osw": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                java.util.zip.GZIPOutputStream gzip = new java.util.zip.GZIPOutputStream(bytes);
                Writer writer = new OutputStreamWriter(gzip, cs(c));
                writer.write(t);
                writer.close();
                return Integer.toString(bytes.size() > 0 ? 1 : 0);
            }
            case "bos.anon.osw": {
                final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                Writer writer = new OutputStreamWriter(new OutputStream() {
                    @Override public void write(int b) {
                        bytes.write(b);
                    }
                }, cs(c));
                writer.write(t);
                writer.flush();
                return hex(bytes.toByteArray());
            }
            case "file.bw.bos.close": {
                Path path = path();
                Writer writer = new BufferedWriter(new OutputStreamWriter(
                    new BufferedOutputStream(new FileOutputStream(path.toFile())), cs(c)));
                writer.write(t);
                writer.close();
                return fileHex(path);
            }
            case "file.ps.bos": {
                Path path = path();
                PrintStream stream = new PrintStream(new BufferedOutputStream(new FileOutputStream(path.toFile())), false, cs(c));
                stream.print(t);
                stream.close();
                return fileHex(path);
            }
            case "bos.osw.innerwrite": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                Writer inner = new OutputStreamWriter(bytes, cs(c));
                Writer outer = new BufferedWriter(inner);
                outer.write(t);
                outer.close();
                try {
                    inner.write("B");
                    inner.flush();
                } catch (java.io.IOException error) {
                    return hex(bytes.toByteArray()) + " " + error.getMessage();
                }
                return hex(bytes.toByteArray()) + " no-error";
            }
            case "bos.osw.innerflush.after": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                Writer inner = new OutputStreamWriter(bytes, cs(c));
                Writer outer = new BufferedWriter(inner);
                outer.write(t);
                outer.close();
                try {
                    inner.flush();
                } catch (java.io.IOException error) {
                    return hex(bytes.toByteArray()) + " " + error.getMessage();
                }
                return hex(bytes.toByteArray()) + " no-error";
            }
            case "file.fw.innerwrite": {
                Path path = path();
                FileWriter inner = new FileWriter(path.toFile(), cs(c));
                Writer outer = new BufferedWriter(inner);
                outer.write(t);
                outer.close();
                try {
                    inner.write("b");
                    inner.close();
                } catch (java.io.IOException error) {
                    return error.getMessage() + " " + fileHex(path);
                }
                return "no-error " + fileHex(path);
            }
            case "file.osw.fosclose": {
                Path path = path();
                FileOutputStream stream = new FileOutputStream(path.toFile());
                Writer writer = new OutputStreamWriter(stream, cs(c));
                writer.write(t);
                writer.close();
                try {
                    stream.write(66);
                } catch (java.io.IOException error) {
                    return error.getMessage() + " " + fileHex(path);
                }
                return "no-error " + fileHex(path);
            }
            case "file.pw.innerwrite": {
                Path path = path();
                Writer inner = new OutputStreamWriter(new FileOutputStream(path.toFile()), cs(c));
                PrintWriter outer = new PrintWriter(inner);
                outer.print(t);
                outer.close();
                try {
                    inner.write("B");
                    inner.flush();
                } catch (java.io.IOException error) {
                    return error.getMessage() + " " + fileHex(path);
                }
                return "no-error " + fileHex(path);
            }
            case "bos.osw.outerafterinner": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                Writer inner = new OutputStreamWriter(bytes, cs(c));
                Writer outer = new BufferedWriter(inner);
                outer.write(t);
                inner.close();
                try {
                    outer.write("b");
                    outer.flush();
                } catch (java.io.IOException error) {
                    return hex(bytes.toByteArray()) + " " + error.getMessage();
                }
                return hex(bytes.toByteArray()) + " no-error";
            }
            case "sw.pw.innerwrite": {
                java.io.StringWriter inner = new java.io.StringWriter();
                PrintWriter outer = new PrintWriter(inner);
                outer.print(t);
                outer.close();
                inner.write("B");
                return units(inner.toString());
            }
            case "file.fw.length.big": {
                Path path = path();
                FileWriter writer = new FileWriter(path.toFile(), cs(c));
                writer.write("a".repeat(9000));
                long length = path.toFile().length();
                writer.close();
                long size = Files.readAllBytes(path).length;
                Files.deleteIfExists(path);
                return length + " " + size;
            }
            case "file.bw.length.big": {
                Path path = path();
                Writer writer = Files.newBufferedWriter(path, cs(c));
                writer.write("a".repeat(20000));
                long length = path.toFile().length();
                writer.close();
                long size = Files.readAllBytes(path).length;
                Files.deleteIfExists(path);
                return length + " " + size;
            }
            case "file.pw.length.big": {
                Path path = path();
                PrintWriter writer = new PrintWriter(path.toFile(), cs(c));
                writer.print("a".repeat(20000));
                long length = path.toFile().length();
                writer.close();
                long size = Files.readAllBytes(path).length;
                Files.deleteIfExists(path);
                return length + " " + size;
            }
            case "file.fw.length.small": {
                Path path = path();
                FileWriter writer = new FileWriter(path.toFile(), cs(c));
                writer.write(t);
                long before = path.toFile().length();
                writer.close();
                return before + " " + path.toFile().length();
            }
            case "file.fw.lines.unflushed": {
                Path path = path();
                FileWriter writer = new FileWriter(path.toFile(), cs(c));
                writer.write("abc");
                long lines = Files.lines(path).count();
                writer.close();
                return Long.toString(lines);
            }
            case "file.bw.fw.innerflush": {
                Path path = path();
                FileWriter inner = new FileWriter(path.toFile(), cs(c));
                Writer outer = new BufferedWriter(inner);
                outer.write(t);
                inner.flush();
                String before = hex(Files.readAllBytes(path));
                outer.close();
                return before + " " + fileHex(path);
            }
            case "file.empty.lines": {
                Path path = path();
                Files.writeString(path, "");
                long lines = Files.lines(path).count();
                return lines + " " + Files.readAllLines(path).size();
            }
            case "bos.osw.nullname": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                Writer writer = new OutputStreamWriter(bytes, (String) null);
                writer.write("A");
                writer.close();
                return hex(bytes.toByteArray());
            }
            case "bos.osw.nullcs": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                Writer writer = new OutputStreamWriter(bytes, (Charset) null);
                writer.write("A");
                writer.close();
                return hex(bytes.toByteArray());
            }
            case "bos.ps.nullname": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                PrintStream stream = new PrintStream(bytes, true, (String) null);
                stream.print("A");
                return hex(bytes.toByteArray());
            }
            case "bos.ps.nullcs": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                PrintStream stream = new PrintStream(bytes, true, (Charset) null);
                stream.print("A");
                return hex(bytes.toByteArray());
            }
            case "file.pw.badname": {
                Path path = path();
                PrintWriter writer = new PrintWriter(path.toString(), "nope");
                writer.print("A");
                writer.close();
                return fileHex(path);
            }
            case "file.ps.badname": {
                Path path = path();
                PrintStream stream = new PrintStream(path.toString(), "nope");
                stream.print("A");
                stream.close();
                return fileHex(path);
            }
            case "bos.osw.badname": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                Writer writer = new OutputStreamWriter(bytes, "nope");
                writer.write("A");
                writer.close();
                return hex(bytes.toByteArray());
            }
            case "bos.osw.nullwrite": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                Writer writer = new OutputStreamWriter(bytes, cs(c));
                writer.write((String) null);
                writer.close();
                return hex(bytes.toByteArray());
            }
            case "bos.bw.nullwrite": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                Writer writer = new BufferedWriter(new OutputStreamWriter(bytes, cs(c)));
                writer.write((String) null);
                writer.close();
                return hex(bytes.toByteArray());
            }
            case "bos.pw.nullwrite": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                PrintWriter writer = new PrintWriter(bytes, false, cs(c));
                writer.write((String) null);
                writer.close();
                return hex(bytes.toByteArray());
            }
            case "file.ps.string.truncate": {
                Path path = path();
                Files.write(path, new byte[] {1, 2, 3});
                PrintStream stream = new PrintStream(path.toString());
                String before = hex(Files.readAllBytes(path));
                stream.close();
                return before;
            }
            case "bos.osw.getencoding.closed": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                OutputStreamWriter writer = new OutputStreamWriter(bytes, cs(c));
                writer.write(t);
                writer.close();
                return String.valueOf(writer.getEncoding());
            }
            case "file.ps.loop": {
                Path path = path();
                PrintStream stream = new PrintStream(new FileOutputStream(path.toFile()), false, cs(c));
                for (int i = 0; i < 700; i++) {
                    stream.println(t + i);
                }
                String before = path.toFile().length() + " " + sum(Files.readAllBytes(path));
                stream.close();
                return before + " " + sum(Files.readAllBytes(path));
            }
            case "file.nio.pw.noflush.close": {
                Path path = path();
                java.io.OutputStream stream = Files.newOutputStream(path);
                PrintWriter writer = new PrintWriter(stream, false, cs(c));
                writer.print(t);
                stream.close();
                return fileHex(path);
            }
            case "file.nio.pw.flush.close": {
                Path path = path();
                java.io.OutputStream stream = Files.newOutputStream(path);
                PrintWriter writer = new PrintWriter(stream, false, cs(c));
                writer.print(t);
                writer.flush();
                stream.close();
                return fileHex(path);
            }
            case "file.lines.shapes": {
                String[] texts = {"", "a", "a\n", "a\n\n", "a\r\nb", "a\rb", "\n", "\r\n", "a\n\nb\n"};
                StringBuilder out = new StringBuilder();
                for (String text : texts) {
                    Path path = path();
                    Files.writeString(path, text);
                    long count = Files.lines(path).count();
                    out.append(count).append(Files.readAllLines(path)).append(';');
                    Files.deleteIfExists(path);
                }
                return out.toString();
            }
            case "file.bw.nio.write.create": {
                Path path = path();
                Files.write(path, new byte[] {0x7e, 0x7e, 0x7e, 0x7e, 0x7e, 0x7e, 0x7e, 0x7e, 0x7e, 0x7e});
                Writer writer = Files.newBufferedWriter(path, cs(c), StandardOpenOption.WRITE, StandardOpenOption.CREATE);
                writer.write(t);
                writer.close();
                return fileHex(path);
            }
            case "file.bw.nio.create.truncate": {
                Path path = path();
                Files.write(path, new byte[] {0x7e, 0x7e, 0x7e, 0x7e, 0x7e, 0x7e, 0x7e, 0x7e, 0x7e, 0x7e});
                Writer writer = Files.newBufferedWriter(path, cs(c), StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
                writer.write(t);
                writer.close();
                return fileHex(path);
            }
            case "bos.osw.getencoding": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                OutputStreamWriter writer = new OutputStreamWriter(bytes, cs(c));
                return String.valueOf(writer.getEncoding());
            }
            case "bos.osw.valueof.lone": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                Writer writer = new OutputStreamWriter(bytes, cs(c));
                writer.write(String.valueOf((char) 0xd83d));
                writer.close();
                return hex(bytes.toByteArray());
            }
            case "bos.osw.substring.lone": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                Writer writer = new OutputStreamWriter(bytes, cs(c));
                writer.write("😀".substring(0, 1));
                writer.close();
                return hex(bytes.toByteArray());
            }
            case "bos.ps.printobj.lone": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                PrintStream stream = new PrintStream(bytes, false, cs(c));
                stream.print((Object) String.valueOf((char) 0xd83d));
                return hex(bytes.toByteArray());
            }
            case "bos.ps.printf.lone": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                PrintStream stream = new PrintStream(bytes, false, cs(c));
                stream.printf("%s", String.valueOf((char) 0xd83d));
                return hex(bytes.toByteArray());
            }
            case "bos.pw.valueof.lone": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                PrintWriter writer = new PrintWriter(bytes, false, cs(c));
                writer.print((Object) String.valueOf((char) 0xd83d));
                writer.close();
                return hex(bytes.toByteArray());
            }
            case "bos.osw.builder.lone": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                Writer writer = new OutputStreamWriter(bytes, cs(c));
                writer.write(new StringBuilder().append((char) (0xd800 + c.length())).toString());
                writer.close();
                return hex(bytes.toByteArray());
            }
            case "bos.osw.newstring.lone": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                Writer writer = new OutputStreamWriter(bytes, cs(c));
                writer.write(new String(new char[] {(char) (0xd800 + c.length())}));
                writer.close();
                return hex(bytes.toByteArray());
            }
            case "bos.osw.chartostring.lone": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                Writer writer = new OutputStreamWriter(bytes, cs(c));
                writer.write(Character.toString((char) (0xd800 + c.length())));
                writer.close();
                return hex(bytes.toByteArray());
            }
            case "bos.osw.concat.lone": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                Writer writer = new OutputStreamWriter(bytes, cs(c));
                char half = (char) (0xd800 + c.length());
                writer.write("" + half);
                writer.close();
                return hex(bytes.toByteArray());
            }
            case "bos.osw.array.lone": {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                Writer writer = new OutputStreamWriter(bytes, cs(c));
                char[] units = {'x', (char) (0xd800 + c.length())};
                writer.write(new String(units, 1, 1));
                writer.close();
                return hex(bytes.toByteArray());
            }
            case "file.pw.printobj.lone": {
                Path path = path();
                PrintWriter writer = new PrintWriter(path.toFile(), cs(c));
                Object half = String.valueOf((char) (0xd800 + c.length()));
                writer.print(half);
                writer.close();
                return fileHex(path);
            }
            case "file.bw.valueof.lone": {
                Path path = path();
                Writer writer = Files.newBufferedWriter(path, cs(c));
                writer.write(String.valueOf((char) 0xd83d));
                writer.close();
                return fileHex(path);
            }
            case "lines.write.cs": {
                Path path = path();
                try {
                    Files.write(path, List.of(t, "x"), cs(c));
                } catch (Exception error) {
                    return exc(error) + " " + state(path);
                }
                return fileHex(path);
            }
            case "lines.write.set": {
                Path path = path();
                TreeSet<String> lines = new TreeSet<>();
                lines.add(t);
                lines.add("x");
                try {
                    Files.write(path, lines, cs(c));
                } catch (Exception error) {
                    return exc(error) + " " + state(path);
                }
                return fileHex(path);
            }
            case "lines.write.sb": {
                Path path = path();
                List<CharSequence> lines = List.of(new StringBuilder(t), "x");
                try {
                    Files.write(path, lines, cs(c));
                } catch (Exception error) {
                    return exc(error) + " " + state(path);
                }
                return fileHex(path);
            }
            case "rd.isr.fis": {
                Path path = path();
                Files.write(path, t.getBytes(cs(c)));
                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(new FileInputStream(path.toFile()), cs(c)))) {
                    return readAll(reader);
                } catch (Exception error) {
                    return exc(error);
                }
            }
            case "rd.isr.name": {
                Path path = path();
                Files.write(path, t.getBytes(cs(c)));
                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(new FileInputStream(path.toFile()), c))) {
                    return readAll(reader);
                } catch (Exception error) {
                    return exc(error);
                }
            }
            case "rd.filereader": {
                Path path = path();
                Files.write(path, t.getBytes(cs(c)));
                try (BufferedReader reader = new BufferedReader(new FileReader(path.toFile(), cs(c)))) {
                    return readAll(reader);
                } catch (Exception error) {
                    return exc(error);
                }
            }
            case "rd.lines.cs": {
                Path path = path();
                Files.write(path, t.getBytes(cs(c)));
                try (java.util.stream.Stream<String> lines = Files.lines(path, cs(c))) {
                    List<String> all = lines.collect(java.util.stream.Collectors.toList());
                    return all.size() + " " + units(String.join("|", all));
                } catch (Exception error) {
                    return exc(error);
                }
            }
            case "rd.readalllines.cs": {
                Path path = path();
                Files.write(path, t.getBytes(cs(c)));
                try {
                    List<String> all = Files.readAllLines(path, cs(c));
                    return all.size() + " " + units(String.join("|", all));
                } catch (Exception error) {
                    return exc(error);
                }
            }
            case "rd.readstring.cs": {
                Path path = path();
                Files.write(path, t.getBytes(cs(c)));
                try {
                    return units(Files.readString(path, cs(c)));
                } catch (Exception error) {
                    return exc(error);
                }
            }
            case "rd.newbr.cs": {
                Path path = path();
                Files.write(path, t.getBytes(cs(c)));
                try (BufferedReader reader = Files.newBufferedReader(path, cs(c))) {
                    return readAll(reader);
                } catch (Exception error) {
                    return exc(error);
                }
            }
            case "rd.raw.even":
                return readRaw(new byte[] {0x00, 0x61, 0x00, (byte) 0xe9, 0x4e, 0x2d}, c, false);
            case "rd.raw.odd":
                return readRaw(new byte[] {0x61, (byte) 0xe9, (byte) 0x80, 0x00, 0x41}, c, false);
            case "rd.raw.bebom":
                return readRaw(new byte[] {(byte) 0xfe, (byte) 0xff, 0x00, 0x61, 0x4e, 0x2d}, c, false);
            case "rd.raw.lebom":
                return readRaw(new byte[] {(byte) 0xff, (byte) 0xfe, 0x61, 0x00, 0x2d, 0x4e}, c, false);
            case "rd.raw.pair":
                return readRaw(new byte[] {(byte) 0xd8, 0x3d, (byte) 0xde, 0x00, 0x00, 0x41}, c, false);
            case "rd.raw.lonehigh":
                return readRaw(new byte[] {(byte) 0xd8, 0x3d, 0x00, 0x41}, c, false);
            case "rd.raw.even.fr":
                return readRaw(new byte[] {0x00, 0x61, 0x00, (byte) 0xe9, 0x4e, 0x2d}, c, true);
            case "rd.raw.empty":
                return readRaw(new byte[0], c, false);
            case "rd.raw.bomonly":
                return readRaw(new byte[] {(byte) 0xfe, (byte) 0xff}, c, false);
            case "lines.write.default": {
                Path path = path();
                Files.write(path, List.of(t, "x"));
                return fileHex(path);
            }
            case "lines.write.readback": {
                Path path = path();
                Path returned = Files.write(path, List.of(t, "x"));
                return returned.equals(path) + " " + Files.exists(path) + " "
                    + units(String.join("|", Files.readAllLines(path))) + " "
                    + units(Files.readString(path)) + " " + Files.readAllBytes(path).length;
            }
            case "lines.write.truncate": {
                Path path = path();
                Files.writeString(path, "0123456789abcd");
                Files.write(path, List.of("a"), cs(c));
                return fileHex(path);
            }
            case "lines.write.emptylist": {
                Path path = path();
                Files.writeString(path, "0123456789abcd");
                Files.write(path, List.<String>of(), cs(c));
                return Files.exists(path) + " " + Files.readAllBytes(path).length;
            }
            case "lines.write.emptyline": {
                Path path = path();
                Files.write(path, List.of(""), cs(c));
                return fileHex(path);
            }
            case "lines.write.append": {
                Path path = path();
                Files.write(path, List.of(t), cs(c), StandardOpenOption.APPEND, StandardOpenOption.CREATE);
                Files.write(path, List.of(t), cs(c), StandardOpenOption.APPEND, StandardOpenOption.CREATE);
                return fileHex(path);
            }
            case "lines.write.null": {
                Path path = path();
                try {
                    Files.write(path, Arrays.asList(t, null), cs(c));
                } catch (Exception error) {
                    return exc(error) + " " + state(path);
                }
                return fileHex(path);
            }
            case "lines.write.array": {
                Path path = path();
                String[] lines = {t, "x"};
                Files.write(path, Arrays.asList(lines), cs(c));
                return fileHex(path);
            }
            case "fos.bom.osw": {
                Path path = path();
                FileOutputStream o = new FileOutputStream(path.toFile());
                o.write(0xEF);
                o.write(0xBB);
                o.write(0xBF);
                Writer w = new OutputStreamWriter(o, cs(c));
                w.write(t);
                w.close();
                return fileHex(path);
            }
            case "nio.bom.osw": {
                Path path = path();
                OutputStream o = Files.newOutputStream(path);
                o.write(0xEF);
                o.write(0xBB);
                o.write(0xBF);
                Writer w = new OutputStreamWriter(o, cs(c));
                w.write(t);
                w.close();
                return fileHex(path);
            }
            case "fos.byte.osw": {
                Path path = path();
                FileOutputStream o = new FileOutputStream(path.toFile());
                o.write(65);
                Writer w = new OutputStreamWriter(o, cs(c));
                w.write(t);
                w.close();
                return fileHex(path);
            }
            case "fos.bytes.osw": {
                Path path = path();
                FileOutputStream o = new FileOutputStream(path.toFile());
                o.write(new byte[] {65, 66});
                Writer w = new OutputStreamWriter(o, cs(c));
                w.write(t);
                w.close();
                return fileHex(path);
            }
            case "fos.osw.then.byte": {
                Path path = path();
                FileOutputStream o = new FileOutputStream(path.toFile());
                Writer w = new OutputStreamWriter(o, cs(c));
                w.write(t);
                w.flush();
                o.write(65);
                w.close();
                return fileHex(path);
            }
            case "nio.osw.then.byte": {
                Path path = path();
                OutputStream o = Files.newOutputStream(path);
                Writer w = new OutputStreamWriter(o, cs(c));
                w.write(t);
                w.flush();
                o.write(65);
                w.close();
                return fileHex(path);
            }
            case "fos.pw.then.byte": {
                Path path = path();
                FileOutputStream o = new FileOutputStream(path.toFile());
                PrintWriter w = new PrintWriter(o);
                w.print(t);
                w.flush();
                o.write(65);
                w.print("b");
                w.close();
                return fileHex(path);
            }
            case "fos.pw.osw.then.byte": {
                Path path = path();
                FileOutputStream o = new FileOutputStream(path.toFile());
                PrintWriter w = new PrintWriter(new OutputStreamWriter(o, cs(c)));
                w.print(t);
                w.flush();
                o.write(65);
                w.print("b");
                w.close();
                return fileHex(path);
            }
            case "fos.osw.unflushed.bytes": {
                Path path = path();
                FileOutputStream o = new FileOutputStream(path.toFile());
                Writer w = new OutputStreamWriter(o, cs(c));
                w.write(t);
                o.write(65);
                o.write(66);
                w.flush();
                w.close();
                return fileHex(path);
            }
            case "fos.two.osw.bom": {
                Path path = path();
                FileOutputStream o = new FileOutputStream(path.toFile());
                Writer a = new OutputStreamWriter(o, cs(c));
                Writer b = new OutputStreamWriter(o, cs(c));
                a.write(t);
                a.flush();
                b.write(t);
                b.flush();
                String closing = close(a) + close(b);
                return fileHex(path) + closing;
            }
            case "fos.two.osw.order": {
                Path path = path();
                FileOutputStream o = new FileOutputStream(path.toFile());
                Writer a = new OutputStreamWriter(o, cs(c));
                Writer b = new OutputStreamWriter(o, cs(c));
                a.write("a");
                b.write("b");
                b.flush();
                a.flush();
                String closing = close(a) + close(b);
                return fileHex(path) + closing;
            }
            case "fos.two.osw.closeorder": {
                Path path = path();
                FileOutputStream o = new FileOutputStream(path.toFile());
                Writer a = new OutputStreamWriter(o, cs(c));
                Writer b = new OutputStreamWriter(o, cs(c));
                a.write("a");
                b.write("b");
                String closing = close(a) + close(b);
                return fileHex(path) + closing;
            }
            case "fos.two.ps": {
                Path path = path();
                FileOutputStream o = new FileOutputStream(path.toFile());
                PrintStream a = new PrintStream(o, true, cs(c));
                PrintStream b = new PrintStream(o, true, cs(c));
                a.print("a");
                b.print("b");
                a.print(t);
                a.close();
                b.close();
                return fileHex(path);
            }
            case "nio.two.osw": {
                Path path = path();
                OutputStream o = Files.newOutputStream(path);
                Writer a = new OutputStreamWriter(o, cs(c));
                a.write(t);
                a.flush();
                o.write(7);
                Writer b = new OutputStreamWriter(o, cs(c));
                b.write(t);
                b.flush();
                String closing = close(a) + close(b);
                return fileHex(path) + closing;
            }
            case "fos.two.pw": {
                Path path = path();
                FileOutputStream o = new FileOutputStream(path.toFile());
                PrintWriter a = new PrintWriter(o);
                PrintWriter b = new PrintWriter(o);
                a.print("a");
                b.print("b");
                b.flush();
                a.flush();
                a.close();
                b.close();
                return fileHex(path);
            }
            case "fos.ps.osw.mix": {
                Path path = path();
                FileOutputStream o = new FileOutputStream(path.toFile());
                PrintStream p = new PrintStream(o, true, StandardCharsets.UTF_8);
                Writer w = new OutputStreamWriter(o, StandardCharsets.UTF_8);
                w.write(t);
                p.print("x");
                w.flush();
                String closing = close(w) + close(p);
                return fileHex(path) + closing;
            }
            case "fos.osw.single": {
                Path path = path();
                FileOutputStream o = new FileOutputStream(path.toFile());
                Writer w = new OutputStreamWriter(o, cs(c));
                w.write(t);
                w.flush();
                w.write("z");
                w.close();
                return fileHex(path);
            }
            case "fos.raw.only": {
                Path path = path();
                FileOutputStream o = new FileOutputStream(path.toFile());
                o.write(65);
                o.write(new byte[] {66, 67});
                o.close();
                return fileHex(path);
            }
            case "del.fw.flush": {
                Path path = path();
                FileWriter w = new FileWriter(path.toFile(), cs(c));
                w.write(t);
                path.toFile().delete();
                w.flush();
                w.close();
                return path.toFile().exists() + " " + path.toFile().length();
            }
            case "del.fw.empty": {
                Path path = path();
                FileWriter w = new FileWriter(path.toFile(), cs(c));
                path.toFile().delete();
                w.close();
                return Boolean.toString(path.toFile().exists());
            }
            case "del.pw.nio": {
                Path path = path();
                PrintWriter w = new PrintWriter(path.toFile(), cs(c));
                w.print(t);
                Files.deleteIfExists(path);
                w.close();
                return Boolean.toString(path.toFile().exists());
            }
            case "del.fos": {
                Path path = path();
                FileOutputStream o = new FileOutputStream(path.toFile());
                o.write(65);
                path.toFile().delete();
                o.write(66);
                o.close();
                return path.toFile().exists() + " " + path.toFile().length();
            }
            case "move.fw": {
                Path path = path();
                Path moved = path();
                FileWriter w = new FileWriter(path.toFile(), cs(c));
                w.write(t);
                Files.move(path, moved);
                w.write("b");
                w.close();
                return "old=" + Files.exists(path) + " new=" + state(moved);
            }
            case "del.after.close": {
                Path path = path();
                FileWriter w = new FileWriter(path.toFile(), cs(c));
                w.write(t);
                w.close();
                boolean deleted = path.toFile().delete();
                return deleted + " " + path.toFile().exists();
            }
            case "del.bw.nio": {
                Path path = path();
                Writer w = Files.newBufferedWriter(path, cs(c));
                w.write(t);
                Files.delete(path);
                w.close();
                return Boolean.toString(Files.exists(path));
            }
            case "del.nio.is.open": {
                Path path = path();
                OutputStream o = Files.newOutputStream(path);
                o.write(65);
                Files.delete(path);
                o.write(66);
                o.close();
                return Boolean.toString(Files.exists(path));
            }
            case "open.fw.noparent.string":
                return open(() -> new FileWriter("u1-nodir-zz/x"));
            case "open.fw.noparent.file":
                return open(() -> new FileWriter(new File("u1-nodir-zz/x")));
            case "open.pw.noparent.string":
                return open(() -> new PrintWriter("u1-nodir-zz/x"));
            case "open.pw.noparent.file":
                return open(() -> new PrintWriter(new File("u1-nodir-zz/x")));
            case "open.fos.noparent.file":
                return open(() -> new FileOutputStream(new File("u1-nodir-zz/x")));
            case "open.fos.noparent.string":
                return open(() -> new FileOutputStream("u1-nodir-zz/x"));
            case "open.nio.bw.noparent":
                return open(() -> Files.newBufferedWriter(Path.of("u1-nodir-zz/x")));
            case "open.nio.ws.noparent":
                return open(() -> Files.writeString(Path.of("u1-nodir-zz/x"), t));
            case "open.nio.wbytes.noparent":
                return open(() -> Files.write(Path.of("u1-nodir-zz/x"), new byte[] {65}));
            case "open.nio.os.noparent":
                return open(() -> Files.newOutputStream(Path.of("u1-nodir-zz/x")));
            case "open.nio.wlines.noparent":
                return open(() -> Files.write(Path.of("u1-nodir-zz/x"), List.of(t)));
            case "open.fw.dir": {
                Path dir = path();
                Files.createDirectory(dir);
                return open(() -> new FileWriter(dir.toFile()));
            }
            case "open.pw.dir": {
                Path dir = path();
                Files.createDirectory(dir);
                return open(() -> new PrintWriter(dir.toFile()));
            }
            case "open.fos.dir": {
                Path dir = path();
                Files.createDirectory(dir);
                return open(() -> new FileOutputStream(dir.toFile()));
            }
            case "open.nio.bw.dir": {
                Path dir = path();
                Files.createDirectory(dir);
                return open(() -> Files.newBufferedWriter(dir));
            }
            case "open.fw.mkdirs.ok": {
                File dir = new File("u1-dd-" + c);
                dir.mkdirs();
                File file = new File(dir, "x");
                FileWriter w = new FileWriter(file);
                w.write(t);
                w.close();
                String result = hex(Files.readAllBytes(file.toPath()));
                file.delete();
                dir.delete();
                return result;
            }
            case "null.osw":
                return open(() -> new OutputStreamWriter((OutputStream) null));
            case "null.osw.cs":
                return open(() -> new OutputStreamWriter((OutputStream) null, cs(c)));
            case "null.pw.os":
                return open(() -> new PrintWriter((OutputStream) null));
            case "null.pw.writer":
                return open(() -> new PrintWriter((Writer) null));
            case "null.ps":
                return open(() -> new PrintStream((OutputStream) null));
            case "null.ps.cs":
                return open(() -> new PrintStream((OutputStream) null, true, cs(c)));
            case "null.fw.string":
                return open(() -> new FileWriter((String) null));
            case "null.fw.file":
                return open(() -> new FileWriter((File) null));
            case "null.pw.string":
                return open(() -> new PrintWriter((String) null));
            case "null.pw.file":
                return open(() -> new PrintWriter((File) null));
            case "null.fos.file":
                return open(() -> new FileOutputStream((File) null));
            case "null.bw":
                return open(() -> new BufferedWriter(null));
            case "null.bw.size":
                return open(() -> new BufferedWriter(null, 8));
            case "bw.size0":
                return open(() -> new BufferedWriter(new StringWriter(), 0));
            case "bw.sizeneg":
                return open(() -> new BufferedWriter(new StringWriter(), -1));
            case "br.size0":
                return open(() -> new BufferedReader(new StringReader("x"), 0));
            case "br.sizeneg":
                return open(() -> new BufferedReader(new StringReader("x"), -1));
            case "bw.size1": {
                StringWriter sw = new StringWriter();
                Writer w = new BufferedWriter(sw, 1);
                w.write(t);
                w.flush();
                return units(sw.toString());
            }
            case "br.size1": {
                BufferedReader r = new BufferedReader(new StringReader(t), 1);
                return readAll(r);
            }
            case "fw.two.trunc": {
                Path path = path();
                FileWriter a = new FileWriter(path.toFile(), cs(c));
                FileWriter b = new FileWriter(path.toFile(), cs(c));
                a.write("aa");
                b.write("b");
                a.close();
                b.close();
                return fileHex(path);
            }
            case "fw.two.offset": {
                Path path = path();
                FileWriter a = new FileWriter(path.toFile(), cs(c));
                a.write("abc");
                a.flush();
                FileWriter b = new FileWriter(path.toFile(), cs(c));
                b.write("d");
                b.flush();
                a.write("e");
                a.flush();
                a.close();
                b.close();
                return fileHex(path);
            }
            case "fw.two.pw": {
                Path path = path();
                PrintWriter a = new PrintWriter(path.toFile(), cs(c));
                PrintWriter b = new PrintWriter(path.toFile(), cs(c));
                a.print(t);
                b.print("b");
                a.close();
                b.close();
                return fileHex(path);
            }
            case "fw.one.ok": {
                Path path = path();
                FileWriter a = new FileWriter(path.toFile(), cs(c));
                a.write(t);
                a.close();
                FileWriter b = new FileWriter(path.toFile(), cs(c));
                b.write("b");
                b.close();
                return fileHex(path);
            }
            case "null.osw.name":
                return open(() -> new OutputStreamWriter((OutputStream) null, c));
            case "null.pw.os.flag":
                return open(() -> new PrintWriter((OutputStream) null, true));
            case "null.pw.writer.flag":
                return open(() -> new PrintWriter((Writer) null, true));
            case "null.ps.flag":
                return open(() -> new PrintStream((OutputStream) null, true));
            case "null.ps.name":
                return open(() -> new PrintStream((OutputStream) null, true, c));
            case "null.fw.string.append":
                return open(() -> new FileWriter((String) null, true));
            case "null.fos.string":
                return open(() -> new FileOutputStream((String) null));
            case "bw.null.size0":
                return open(() -> new BufferedWriter(null, 0));
            case "br.null.size0":
                return open(() -> new BufferedReader(null, 0));
            case "null.pw.string.cs":
                return open(() -> new PrintWriter((String) null, c));
            case "open.fw.abs.dir":
                return open("/tmp/u1-never", () -> new FileWriter("/tmp"));
            case "open.fos.abs.dir":
                return open("/tmp/u1-never", () -> new FileOutputStream("/tmp"));
            case "open.pw.abs.dir":
                return open("/tmp/u1-never", () -> new PrintWriter("/tmp"));
            case "open.fw.abs.noparent":
                return open("/nonexistent-dir-zz/x", () -> new FileWriter("/nonexistent-dir-zz/x"));
            case "open.fos.abs.noparent":
                return open("/nonexistent-dir-zz/x", () -> new FileOutputStream("/nonexistent-dir-zz/x"));
            case "open.fos.abs.noparent.file":
                return open("/nonexistent-dir-zz/x",
                    () -> new FileOutputStream(new File("/nonexistent-dir-zz/x")));
            case "open.pw.abs.noparent":
                return open("/nonexistent-dir-zz/x", () -> new PrintWriter("/nonexistent-dir-zz/x"));
            case "open.fw.fileparent": {
                Path file = path();
                Files.write(file, new byte[] {65});
                return open(file + "/x", () -> new FileWriter(file + "/x"));
            }
            case "open.fw.root":
                return open("/u1-never-root-file", () -> new FileWriter("/u1-never-root-file"));
            case "open.nio.ws.dir": {
                Path dir = path();
                Files.createDirectory(dir);
                return open(() -> Files.writeString(dir, t));
            }
            case "tmp.ws.ok": {
                Path path = Path.of("/tmp/u1-tmp-" + c + "-ws");
                Files.writeString(path, t, cs(c));
                return state(path) + deleted(path);
            }
            case "tmp.write.ok": {
                Path path = Path.of("/tmp/u1-tmp-" + c + "-w");
                Files.write(path, t.getBytes(cs(c)));
                return state(path) + deleted(path);
            }
            case "tmp.fw.ok": {
                Path path = Path.of("/tmp/u1-tmp-" + c + "-fw");
                FileWriter w = new FileWriter(path.toFile(), cs(c));
                w.write(t);
                w.close();
                return state(path) + deleted(path);
            }
            case "tmp.fos.ok": {
                Path path = Path.of("/tmp/u1-tmp-" + c + "-fos");
                FileOutputStream o = new FileOutputStream(path.toFile());
                o.write(65);
                o.close();
                return state(path) + deleted(path);
            }
            case "tmp.deep.noparent":
                return open("/tmp/u1-never-dir/x", () -> new FileWriter("/tmp/u1-never-dir/x"));
            default:
                return "unknown route";
        }
    }
}
