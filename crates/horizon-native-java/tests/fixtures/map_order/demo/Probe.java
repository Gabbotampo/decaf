package demo;

import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Hashtable;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

public final class Probe {
    private static final String[] WORDS = {
        "zeta", "alpha", "mid", "Beta", "k1", "k2", "k10", "omega", "pi", "rho", "tau", "phi", "chi", "psi"
    };

    public record Key(int id) {}

    public enum Color { RED, GREEN, BLUE }

    /** Equal keys of one hash: a bin past eight of them becomes a tree. */
    public record Same(String text) implements Comparable<Same> {
        public int hashCode() {
            return 7;
        }

        public int compareTo(Same other) {
            return text.compareTo(other.text);
        }
    }

    private static final Map<String, Integer> SHARED = new ConcurrentHashMap<>();

    private static <M extends Map<Object, Object>> M fill(M map, int words) {
        for (int i = 0; i < words; i++) {
            map.put(WORDS[i], i);
        }
        return map;
    }

    public static String chm() { return fill(new ConcurrentHashMap<>(), 8).toString(); }
    public static String chmGrown() { return fill(new ConcurrentHashMap<>(), 14).toString(); }
    public static String chmSized() { return fill(new ConcurrentHashMap<>(3), 8).toString(); }
    public static String chmLoad() { return fill(new ConcurrentHashMap<>(20, 0.5f), 8).toString(); }
    public static String chmWriters() { return fill(new ConcurrentHashMap<>(2, 1f, 40), 8).toString(); }
    public static String table() { return fill(new Hashtable<>(), 8).toString(); }
    public static String tableGrown() { return fill(new Hashtable<>(), 14).toString(); }
    public static String tableSized() { return fill(new Hashtable<>(3, 2f), 8).toString(); }
    public static String weak() { return fill(new WeakHashMap<>(), 8).toString(); }
    public static String weakGrown() { return fill(new WeakHashMap<>(), 14).toString(); }
    public static String weakSized() { return fill(new WeakHashMap<>(40, 0.25f), 8).toString(); }
    public static String properties() { return fill(new Properties(), 14).toString(); }
    public static String propertiesSized() { return fill(new Properties(60), 8).toString(); }

    public static String setProperties() {
        Properties p = new Properties();
        for (String word : WORDS) {
            p.setProperty(word, word);
        }
        return p.toString();
    }

    public static String views() {
        Map<Object, Object> m = fill(new ConcurrentHashMap<>(), 8);
        return m.keySet() + "|" + m.values() + "|" + m.entrySet();
    }

    public static String iterated() {
        StringBuilder out = new StringBuilder();
        for (Map.Entry<Object, Object> e : fill(new ConcurrentHashMap<>(), 8).entrySet()) {
            out.append(e.getKey()).append(e.getValue()).append(' ');
        }
        for (Object key : fill(new Hashtable<>(), 8).keySet()) {
            out.append(key).append(' ');
        }
        for (Object value : fill(new WeakHashMap<>(), 8).values()) {
            out.append(value).append(' ');
        }
        return out.toString();
    }

    public static String forEach() {
        StringBuilder out = new StringBuilder();
        fill(new ConcurrentHashMap<>(), 8).forEach((k, v) -> out.append(k).append(v));
        fill(new Hashtable<>(), 8).forEach((k, v) -> out.append(k).append(v));
        fill(new WeakHashMap<>(), 8).forEach((k, v) -> out.append(k).append(v));
        return out.toString();
    }

    public static String streamed() {
        StringBuilder out = new StringBuilder();
        fill(new ConcurrentHashMap<>(), 8).keySet().stream().forEach(out::append);
        fill(new ConcurrentHashMap<>(), 8).entrySet().stream().map(Map.Entry::getValue).forEach(out::append);
        fill(new Hashtable<>(), 8).keySet().stream().forEach(out::append);
        fill(new WeakHashMap<>(), 14).keySet().stream().forEach(out::append);
        fill(new WeakHashMap<>(), 14).values().stream().limit(3).forEach(out::append);
        return out.toString();
    }

    public static String computed() {
        Map<Object, Object> m = new ConcurrentHashMap<>();
        for (String word : WORDS) {
            m.computeIfAbsent(word, String::valueOf);
        }
        m.compute("one", (k, v) -> 1);
        m.merge("two", 2, (a, b) -> a);
        m.putIfAbsent("three", 3);
        m.computeIfPresent("mid", (k, v) -> null);
        return m.toString();
    }

    public static String removed() {
        Map<Object, Object> m = fill(new ConcurrentHashMap<>(), 14);
        m.remove("alpha");
        m.remove("tau");
        m.remove("Beta");
        m.put("alpha", "again");
        return m.toString();
    }

    public static String shrunk() {
        Map<Object, Object> m = fill(new Hashtable<>(), 14);
        m.clear();
        return fill(m, 5).toString();
    }

    public static String copies() {
        Map<Object, Object> source = fill(new LinkedHashMap<>(), 14);
        return new ConcurrentHashMap<>(source) + "|" + new Hashtable<>(source) + "|" + new WeakHashMap<>(source);
    }

    public static String copiesOfCopies() {
        Map<Object, Object> m = fill(new ConcurrentHashMap<>(), 14);
        return new Hashtable<>(m) + "|" + new HashMap<>(m) + "|" + new LinkedHashMap<>(m) + "|" + new ArrayList<>(m.keySet());
    }

    public static String putAll() {
        Map<Object, Object> more = fill(new LinkedHashMap<>(), 14);
        Map<Object, Object> chm = new ConcurrentHashMap<>(Map.of("one", 1));
        chm.putAll(more);
        Map<Object, Object> weak = new WeakHashMap<>(4);
        weak.put("one", 1);
        weak.putAll(more);
        Map<Object, Object> table = new Hashtable<>(2);
        table.putAll(more);
        return chm + "|" + weak + "|" + table;
    }

    public static String integers() {
        Map<Object, Object> m = new ConcurrentHashMap<>();
        for (int i = 0; i < 20; i++) {
            m.put(i * 37 - 200, i);
        }
        m.put(3L, "long");
        m.put('c', "char");
        m.put(2.5, "double");
        m.put(true, "boolean");
        return m.toString();
    }

    public static String records() {
        Map<Object, Object> m = new ConcurrentHashMap<>();
        for (int i = 0; i < 20; i++) {
            m.put(new Key(i * 37), i);
        }
        m.remove(new Key(74));
        return m.toString();
    }

    public static String nested() {
        Map<Object, Object> inner = new ConcurrentHashMap<>();
        List<Object> outer = new ArrayList<>();
        outer.add(inner);
        fill(inner, 12);
        return outer.toString();
    }

    public static String shared() {
        for (String word : WORDS) {
            SHARED.merge(word, 1, Integer::sum);
        }
        return SHARED.toString();
    }

    public static String extended() {
        class Registry extends ConcurrentHashMap<Object, Object> {
            Registry() {
                super(2);
            }
        }
        return fill(new Registry(), 12).toString();
    }

    public static String equality() {
        Map<Object, Object> m = fill(new ConcurrentHashMap<>(), 8);
        Map<Object, Object> t = fill(new Hashtable<>(), 8);
        return m.equals(t) + "," + (m.hashCode() == t.hashCode()) + "," + m.keySet().equals(new HashSet<>(t.keySet()));
    }

    // One entry has one order, whatever its hash.
    public static String single() {
        Map<Object, Object> m = new ConcurrentHashMap<>();
        m.put(Color.RED, 1);
        Map<Object, Object> w = new WeakHashMap<>();
        w.put(null, 1);
        return m.toString() + w;
    }

    public static String lookupsOfIdentityKeys() {
        Map<Object, Object> m = new ConcurrentHashMap<>();
        for (Color color : Color.values()) {
            m.put(color, color.ordinal());
        }
        m.remove(Color.GREEN);
        return m.size() + "," + m.get(Color.BLUE) + "," + m.containsKey(Color.GREEN) + "," + m.containsValue(0);
    }

    public static String orderAfterIdentityKey() {
        Map<Object, Object> m = fill(new ConcurrentHashMap<>(), 8);
        m.put(Color.RED, 1);
        m.remove(Color.RED);
        return m.toString();
    }

    // Java's order changes from run to run, or comes from a tree: counted.
    public static String countedEnums() {
        Map<Object, Object> m = new ConcurrentHashMap<>();
        m.put(Color.RED, 1);
        m.put(Color.BLUE, 2);
        return "" + (m.toString().length() == 15);
    }

    public static String countedNullKey() {
        Map<Object, Object> m = fill(new WeakHashMap<>(), 8);
        m.put(null, 1);
        return "" + (m.keySet().toString().length() > 0);
    }

    public static String countedCopy() {
        Map<Object, Object> m = new Hashtable<>();
        m.put(Color.RED, 1);
        m.put(Color.BLUE, 2);
        return "" + (new LinkedHashMap<>(m).toString().length() == 15);
    }

    public static String countedInside() {
        Map<Object, Object> m = new ConcurrentHashMap<>();
        m.put(Color.RED, 1);
        m.put(Color.BLUE, 2);
        List<Object> outer = new ArrayList<>();
        outer.add(m);
        return "" + (outer.toString().length() == 17);
    }

    public static String countedHashMap() {
        Map<Object, Object> m = new HashMap<>();
        m.put(Color.RED, 1);
        m.put(Color.BLUE, 2);
        return "" + (m.toString().length() == 15);
    }

    public static String countedForEach() {
        Map<Object, Object> m = new Hashtable<>();
        m.put(Color.RED, 1);
        m.put(Color.BLUE, 2);
        StringBuilder out = new StringBuilder();
        m.forEach((k, v) -> out.append(k));
        return "" + (out.length() == 7);
    }

    public static String countedTree() {
        Map<Object, Object> m = new ConcurrentHashMap<>(100);
        for (String word : WORDS) {
            m.put(new Same(word), 1);
        }
        return "" + (m.toString().length() > 0);
    }

    private static String thrown(Runnable call) {
        try {
            call.run();
            return "none";
        } catch (RuntimeException e) {
            return e.toString();
        }
    }

    public static String refusedSizes() {
        return thrown(() -> new ConcurrentHashMap<>(-1)) + "|" + thrown(() -> new ConcurrentHashMap<>(-1, 0.5f))
                + "|" + thrown(() -> new ConcurrentHashMap<>(1, 0f)) + "|" + thrown(() -> new ConcurrentHashMap<>(1, 1f, 0))
                + "|" + thrown(() -> new Hashtable<>(-1, 0f)) + "|" + thrown(() -> new Hashtable<>(1, Float.NaN))
                + "|" + thrown(() -> new WeakHashMap<>(-1)) + "|" + thrown(() -> new WeakHashMap<>(1, 0f))
                + "|" + thrown(() -> new Properties(-1));
    }

    public static String nullCopies() {
        return thrown(() -> new ConcurrentHashMap<>((Map<Object, Object>) null))
                + "|" + thrown(() -> new Hashtable<>((Map<Object, Object>) null))
                + "|" + thrown(() -> new WeakHashMap<>((Map<Object, Object>) null));
    }

    public static String nullKeys() {
        return thrown(() -> new Hashtable<>().contains(null)) + "|" + thrown(() -> new ConcurrentHashMap<>().put("a", null)) + "|" + thrown(() -> new Hashtable<>().put(null, "a"));
    }

    // Writes `java25.txt`: one `row=answer` line per name in the arguments.
    public static void main(String[] rows) throws Exception {
        for (String row : rows) {
            Object answer;
            try {
                answer = Probe.class.getMethod(row).invoke(null);
            } catch (InvocationTargetException e) {
                answer = e.getCause();
            }
            System.out.println(row + "=" + answer);
        }
    }
}
