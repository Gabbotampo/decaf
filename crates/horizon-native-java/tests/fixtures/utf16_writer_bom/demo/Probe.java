package demo;

import java.io.BufferedOutputStream;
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
            + REVIEW_LONE_ROUTES.length * CHARSETS.length];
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
            default:
                return "unknown route";
        }
    }
}
