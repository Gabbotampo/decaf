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
import java.util.function.Function;
import java.util.function.IntFunction;
import java.util.stream.Collectors;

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

    static class OwnWeak extends WeakHashMap<Integer, Integer> {}

    /** Every value stays with its key when a map is given itself, and the table may grow. */
    public static String putAllOfItself() {
        StringBuilder out = new StringBuilder();
        for (Map<Object, Object> m : List.<Map<Object, Object>>of(new ConcurrentHashMap<>(), new Hashtable<>(),
                new WeakHashMap<>(), new Properties(), new HashMap<>())) {
            for (int i = 0; i < 9; i++) m.put(i * 101, i);
            m.putAll(m);
            m.putAll(Collections.unmodifiableMap(m));
            m.put(7, "last");
            for (int i = 0; i < 9; i++) out.append(m.get(i * 101));
            out.append(m).append(m.remove(303)).append(m).append('|');
        }
        return out.toString();
    }

    /** `ConcurrentHashMap.putAll` of an empty map may still grow the table. */
    public static String putAllOfNothing() {
        StringBuilder out = new StringBuilder();
        for (int size = 4; size < 13; size++) {
            for (Map<Object, Object> m : List.<Map<Object, Object>>of(new ConcurrentHashMap<>(), new Hashtable<>(),
                    new WeakHashMap<>(), new Properties())) {
                for (int i = 0; i < size; i++) m.put(i * 101, i);
                m.putAll(Map.of());
                out.append(m.keySet());
            }
        }
        return out.toString();
    }

    public static String wrapped() {
        StringBuilder out = new StringBuilder();
        for (Map<Object, Object> m : List.<Map<Object, Object>>of(new ConcurrentHashMap<>(), new Hashtable<>(),
                new WeakHashMap<>())) {
            for (int i = 0; i < 9; i++) m.put(i * 101, i);
            Map<Object, Object> shown = Collections.unmodifiableMap(m);
            shown.forEach((k, v) -> out.append(k).append(v).append(' '));
            out.append(shown.keySet().stream().map(String::valueOf).collect(Collectors.joining(","))).append(shown).append('|');
        }
        OwnWeak own = new OwnWeak();
        for (int i = 0; i < 9; i++) own.put(i * 101, i);
        return out.append(own.values().stream().map(String::valueOf).collect(Collectors.joining(","))).toString();
    }

    /** A set over a map refuses `null` as the map does. */
    public static String setsRefuseNull() {
        StringBuilder out = new StringBuilder();
        for (Map<Object, Boolean> m : List.<Map<Object, Boolean>>of(new ConcurrentHashMap<>(), new HashMap<>(),
                new LinkedHashMap<>())) {
            for (String start : new String[] {"", "a"}) {
                m.clear();
                Set<Object> s = Collections.newSetFromMap(m);
                if (!start.isEmpty()) s.add(start);
                for (int call = 0; call < 3; call++) {
                    try {
                        out.append(call == 0 ? s.contains(null) : call == 1 ? s.remove(null) : s.add(null));
                    } catch (NullPointerException e) {
                        out.append(e.getMessage());
                    }
                    out.append(s.size()).append(' ');
                }
            }
        }
        return out.toString();
    }

    public static String constructorReferences() {
        StringBuilder out = new StringBuilder();
        for (IntFunction<Map<Integer, Integer>> make : List.<IntFunction<Map<Integer, Integer>>>of(ConcurrentHashMap::new,
                Hashtable::new, WeakHashMap::new, HashMap::new)) {
            Map<Integer, Integer> m = make.apply(64);
            for (int k : new int[] {2, 17, 90}) m.put(k, k);
            out.append(m);
        }
        Map<Integer, Map<Integer, Integer>> bySize = new HashMap<>();
        Map<Integer, Integer> held = bySize.computeIfAbsent(64, ConcurrentHashMap::new);
        held.put(17, 1);
        held.put(2, 1);
        Function<Map<Integer, Integer>, Map<Integer, Integer>> copy = Hashtable::new;
        return out.append(held).append(copy.apply(held)).toString();
    }

    public static String countedParallel() {
        Map<Integer, Integer> m = new ConcurrentHashMap<>();
        for (int i = 0; i < 40; i++) m.put(i, i);
        return "" + m.keySet().parallelStream().map(String::valueOf).collect(Collectors.joining()).length();
    }

    /** More bins than the runtime makes. */
    public static String countedHuge() {
        Map<Integer, Integer> m = new ConcurrentHashMap<>(100_000_000);
        m.put(1, 1);
        m.put(2, 2);
        return m.get(1) + "" + m.get(2) + m.size() + m;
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

    /** Eight keys of one bin, `write` on each of them and on a ninth, then two keys that show the table's size. */
    private static String deep(int capacity, java.util.function.BiConsumer<Map<Object, Object>, Object> write) {
        StringBuilder out = new StringBuilder();
        for (int at = 0; at <= 8; at++) {
            Map<Object, Object> m = new ConcurrentHashMap<>(capacity);
            for (int i = 0; i < 8; i++) {
                m.put(i * 32, i * 32);
            }
            write.accept(m, at * 32);
            m.put(33, 0);
            m.put(1, 0);
            out.append(m.keySet());
        }
        return out.toString();
    }

    // A write that passes eight nodes resizes a small table, also when it adds nothing.
    public static String deepPut() {
        return deep(8, (m, k) -> m.put(k, -1)) + deep(20, (m, k) -> m.put(k, -1));
    }

    public static String deepPutIfAbsent() {
        return deep(8, (m, k) -> m.putIfAbsent(k, -1)) + deep(20, (m, k) -> m.putAll(Map.of(k, -1)));
    }

    public static String deepCompute() {
        return deep(8, (m, k) -> m.compute(k, (a, b) -> -1)) + deep(20, (m, k) -> m.compute(k, (a, b) -> null));
    }

    public static String deepComputeIfAbsent() {
        return deep(8, (m, k) -> m.computeIfAbsent(k, a -> -1)) + deep(20, (m, k) -> m.computeIfAbsent(k, a -> null));
    }

    public static String deepMerge() {
        return deep(8, (m, k) -> m.merge(k, -1, (a, b) -> a)) + deep(20, (m, k) -> m.merge(k, -1, (a, b) -> null));
    }

    // These never look at the length.
    public static String deepOthers() {
        return deep(8, (m, k) -> m.computeIfPresent(k, (a, b) -> -1)) + deep(8, (m, k) -> m.computeIfPresent(k, (a, b) -> null))
                + deep(8, (m, k) -> m.replace(k, -1)) + deep(8, (m, k) -> m.remove(k));
    }

    // `setValue` is a `put`, under the iterator that gave the entry.
    public static String countedDeepSetValue() {
        return deep(8, (m, k) -> {
            for (Map.Entry<Object, Object> e : m.entrySet()) {
                if (e.getKey().equals(k)) {
                    e.setValue(-1);
                }
            }
        });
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
