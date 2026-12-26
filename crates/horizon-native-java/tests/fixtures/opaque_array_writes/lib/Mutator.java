package lib;

import demo.Probe;
import java.util.List;
import java.util.function.Supplier;

// Left out of the jar decaf runs: every call to it is opaque.
public final class Mutator {
    private static Object kept;

    public static void run(Runnable callback) {
        callback.run();
    }

    public static void write(Object[] a) {
        a[0] = "b";
    }

    public static void write(int[] a) {
        a[0] = 2;
    }

    public static void write(boolean[] a) {
        a[0] = false;
    }

    public static void write(byte[] a) {
        a[0] = 2;
    }

    public static void write(char[] a) {
        a[0] = 'b';
    }

    public static void write(short[] a) {
        a[0] = 2;
    }

    public static void write(long[] a) {
        a[0] = 2L;
    }

    public static void write(float[] a) {
        a[0] = 2.5f;
    }

    public static void write(double[] a) {
        a[0] = 2.5;
    }

    public static void writeText(byte[] a) {
        a[0] = 'B';
    }

    public static void writeStatics() {
        Probe.objects[0] = "b";
        Probe.ints[0] = 2;
    }

    public static void writeInner(int[][] grid) {
        grid[0][0] = 2;
    }

    public static void replaceInner(int[][] grid) {
        grid[0] = new int[] {5};
    }

    public static void writeBox(Probe.Box box) {
        box.values()[0] = 2;
    }

    public static void writeList(List<int[]> list) {
        list.get(0)[0] = 2;
    }

    public static void writeMap(java.util.Map<String, int[]> map) {
        map.get("k")[0] = 2;
    }

    public static void writeHolder(Probe.Holder holder) {
        holder.values[0] = 2;
    }

    public static void writeCaptured(Supplier<int[]> supplier) {
        supplier.get()[0] = 2;
    }

    public static void writeFirst(List<Object> view) {
        view.set(0, "b");
    }

    public static void writeAny(Object array) {
        java.lang.reflect.Array.set(array, 0, 2);
    }

    public static void writeBeyondBound(Object[] wide) {
        Probe.table[0] = 2;
    }

    public static void touch() {}

    public static void keep(Object value) {
        kept = value;
    }

    public static void writeKept() {
        if (kept instanceof int[] a) {
            a[0] = 2;
        } else if (kept instanceof byte[] a) {
            a[0] = 2;
        } else if (kept instanceof String[] a) {
            a[0] = "b";
        } else if (kept instanceof Object[] a) {
            ((int[]) a[0])[0] = 2;
        }
    }

    public static void writeArrays(Iterable<int[]> arrays) {
        for (int[] a : arrays) {
            a[0] = 2;
        }
    }

    public static void writeStream(java.util.stream.Stream<int[]> arrays) {
        arrays.forEach(a -> a[0] = 2);
    }

    @SuppressWarnings("unchecked")
    public static void writeThrown(Throwable thrown) {
        Throwable holder = thrown.getCause() != null ? thrown.getCause() : thrown.getSuppressed()[0];
        Object value = ((Probe.Carrier) holder).value;
        if (value instanceof int[] a) {
            a[0] = 2;
        } else {
            ((List<String>) value).set(0, "b");
        }
    }
}
