package demo;

import java.util.*;
import java.util.concurrent.*;

/** Keys found by value on the maps and sets that are no HashMap. */
public final class Probe {
    static StringBuilder log = new StringBuilder();

    static final class K {
        final String n;
        final int id;
        final int h;

        K(String n, int id, int h) {
            this.n = n;
            this.id = id;
            this.h = h;
        }

        @Override
        public int hashCode() {
            log.append("h").append(n).append(' ');
            return h;
        }

        @Override
        public boolean equals(Object o) {
            log.append("e(").append(n).append(',');
            log.append(o instanceof K k ? k.n : String.valueOf(o)).append(") ");
            return o instanceof K k && k.id == id;
        }

        @Override
        public String toString() {
            return n;
        }
    }

    static final class V {
        final String n;

        V(String n) {
            this.n = n;
        }

        @Override
        public boolean equals(Object o) {
            log.append("v(").append(n).append(',');
            log.append(o instanceof V v ? v.n : String.valueOf(o)).append(") ");
            return o instanceof V;
        }

        @Override
        public int hashCode() {
            return 1;
        }

        @Override
        public String toString() {
            return n;
        }
    }

    static final class Mutable {
        int h;

        Mutable(int h) {
            this.h = h;
        }

        @Override
        public int hashCode() {
            return h;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Mutable m && m.h == h;
        }
    }

    record R(int a, String b) {}

    static final class UuidMap extends ConcurrentHashMap<UUID, Integer> {
        int total(UUID id) {
            return getOrDefault(id, 0) + super.get(new UUID(1, 2));
        }
    }

    static K a() {
        return new K("A", 1, 7);
    }

    static K s() {
        return new K("S", 1, 7);
    }

    static String took(Object answer) {
        String out = answer + " " + log.toString().trim() + ";";
        log.setLength(0);
        return out;
    }

    static String thrown(Runnable call) {
        log.setLength(0);
        try {
            call.run();
            return took("none");
        } catch (RuntimeException e) {
            return took(e.getClass().getSimpleName() + ":" + e.getMessage());
        }
    }

    static Map<K, V> one(Map<K, V> map) {
        map.put(s(), new V("s"));
        log.setLength(0);
        return map;
    }

    static String lookups(Map<K, V> m) {
        StringBuilder out = new StringBuilder();
        one(m);
        out.append(took(m.get(a())));
        out.append(took(m.get(new K("B", 2, 7))));
        out.append(took(m.get(new K("C", 1, 8))));
        out.append(took(m.containsKey(a())));
        out.append(took(m.getOrDefault(a(), new V("d"))));
        out.append(took(m.containsValue(new V("w"))));
        out.append(took(m.put(a(), new V("p")) + "" + m.values()));
        out.append(took(m.putIfAbsent(a(), new V("q")) + "" + m.keySet()));
        out.append(took(m.replace(a(), new V("r"))));
        out.append(took(m.replace(new K("B", 2, 9), new V("r"))));
        out.append(took(m.replace(a(), new V("o"), new V("n")) + "" + m.values()));
        out.append(took(m.remove(a(), new V("x")) + "" + m.size()));
        out.append(took(m.remove(new K("B", 2, 9))));
        one(m);
        out.append(took(m.remove(a()) + "" + m.size()));
        out.append(took(m.get(a())));
        out.append(took(m.containsKey(a())));
        out.append(took(m.remove(a())));
        return out.toString();
    }

    public static String concurrentLookups() {
        return lookups(new ConcurrentHashMap<>());
    }

    public static String hashtableLookups() {
        return lookups(new Hashtable<>());
    }

    public static String weakLookups() {
        return lookups(new WeakHashMap<>());
    }

    static String sameObject(Map<K, V> m) {
        K key = s();
        V value = new V("s");
        m.put(key, value);
        log.setLength(0);
        StringBuilder out = new StringBuilder();
        out.append(took(m.get(key)));
        out.append(took(m.containsKey(key)));
        out.append(took(m.put(key, value)));
        out.append(took(m.replace(key, value, value)));
        out.append(took(m.remove(key, value)));
        return out.toString();
    }

    public static String sameObjects() {
        return sameObject(new ConcurrentHashMap<>())
                + sameObject(new Hashtable<>())
                + sameObject(new WeakHashMap<>());
    }

    static String computes(Map<K, V> m) {
        StringBuilder out = new StringBuilder();
        one(m);
        out.append(took(m.computeIfAbsent(a(), k -> new V("f"))));
        out.append(took(m.computeIfPresent(a(), (k, v) -> new V("g" + k + v))));
        out.append(took(m.compute(a(), (k, v) -> new V("i" + k + v))));
        out.append(took(m.merge(a(), new V("j"), (x, y) -> new V("m" + x + y))));
        out.append(took(m.computeIfPresent(new K("B", 2, 7), (k, v) -> new V("no"))));
        out.append(took(m.computeIfAbsent(new K("B", 2, 7), k -> null)));
        out.append(took(m.compute(a(), (k, v) -> null) + "" + m.size()));
        out.append(took(m.compute(a(), (k, v) -> new V("new"))));
        out.append(took(m.get(a())));
        m.clear();
        log.setLength(0);
        out.append(took(m.computeIfAbsent(a(), k -> new V("c"))));
        out.append(took(m.merge(new K("B", 2, 9), new V("d"), (x, y) -> y)));
        out.append(took(m.get(a()) + "" + m.get(new K("Bb", 2, 9)) + m.size()));
        return out.toString();
    }

    public static String concurrentComputes() {
        return computes(new ConcurrentHashMap<>());
    }

    public static String hashtableComputes() {
        return computes(new Hashtable<>());
    }

    public static String weakComputes() {
        return computes(new WeakHashMap<>());
    }

    static String bareViews(Map<K, V> m) {
        one(m);
        StringBuilder out = new StringBuilder();
        out.append(took(m.keySet().contains(a())));
        out.append(took(m.keySet().contains(new K("B", 2, 7))));
        out.append(took(m.entrySet().contains(Map.entry(a(), new V("x")))));
        out.append(took(m.entrySet().contains(Map.entry(new K("B", 2, 9), new V("x")))));
        out.append(took(m.keySet().containsAll(List.of(a()))));
        return out.toString();
    }

    public static String views() {
        return bareViews(new ConcurrentHashMap<>())
                + bareViews(new Hashtable<>())
                + bareViews(new WeakHashMap<>());
    }

    static String mapEquals(Map<K, V> m) {
        one(m);
        Map<K, V> other = new HashMap<>();
        other.put(a(), new V("o"));
        log.setLength(0);
        StringBuilder out = new StringBuilder();
        out.append(took(m.equals(other)));
        out.append(took(other.equals(m)));
        out.append(took(m.equals(new HashMap<>())));
        other.clear();
        other.putAll(m);
        out.append(took(other.keySet() + "" + other.values()));
        other.clear();
        other.put(a(), new V("z"));
        log.setLength(0);
        m.putAll(other);
        out.append(took(m.values()));
        out.append(took(new HashMap<>(m).get(a())));
        return out.toString();
    }

    public static String mapsEqual() {
        return mapEquals(new ConcurrentHashMap<>())
                + mapEquals(new Hashtable<>())
                + mapEquals(new WeakHashMap<>());
    }

    public static String copies() {
        Map<K, Integer> source = new LinkedHashMap<>();
        source.put(s(), 1);
        source.put(new K("T", 2, 9), 2);
        log.setLength(0);
        StringBuilder out = new StringBuilder();
        out.append(took(new ConcurrentHashMap<>(source).get(a())));
        out.append(took(new Hashtable<>(source).get(a())));
        out.append(took(new WeakHashMap<>(source).get(a())));
        List<K> keys = List.of(s(), new K("T", 2, 9), a());
        out.append(took(new CopyOnWriteArraySet<>(keys).size()));
        return out.toString();
    }

    static String setOps(Set<K> set) {
        StringBuilder out = new StringBuilder();
        set.add(s());
        log.setLength(0);
        out.append(took(set.add(a())));
        out.append(took(set.contains(a())));
        out.append(took(set.contains(new K("B", 2, 7))));
        out.append(took(set.contains(new K("C", 1, 8))));
        out.append(took(set.remove(a()) + "" + set.size()));
        out.append(took(set.addAll(List.of(new K("B", 2, 9), new K("D", 2, 9))) + "" + set.size()));
        out.append(took(set.containsAll(List.of(new K("E", 2, 9)))));
        out.append(took(set.removeAll(List.of(new K("F", 2, 9))) + "" + set.size()));
        out.append(took(set.equals(Set.of())));
        set.add(a());
        Set<K> other = new HashSet<>();
        other.add(s());
        log.setLength(0);
        out.append(took(set.equals(other)));
        out.append(took(other.equals(set)));
        out.append(took(set.retainAll(List.of(a())) + "" + set.size()));
        out.append(took(set.retainAll(List.of()) + "" + set.size()));
        return out.toString();
    }

    public static String copyOnWriteSets() {
        return setOps(new CopyOnWriteArraySet<>());
    }

    public static String setsFromHashMaps() {
        return setOps(Collections.newSetFromMap(new HashMap<>()))
                + setOps(Collections.newSetFromMap(new LinkedHashMap<>()));
    }

    public static String setsFromConcurrentMaps() {
        return setOps(Collections.newSetFromMap(new ConcurrentHashMap<>()));
    }

    public static String sameElement() {
        K key = s();
        Set<K> cow = new CopyOnWriteArraySet<>();
        cow.add(key);
        log.setLength(0);
        StringBuilder out = new StringBuilder();
        out.append(took(cow.add(key)));
        out.append(took(cow.contains(key)));
        out.append(took(cow.remove(key)));
        return out.toString();
    }

    static String values(Map<Object, Integer> m, Object stored, Object equal) {
        m.put(stored, 5);
        String out = "" + m.get(equal) + m.containsKey(equal) + m.put(equal, 6) + m.size();
        out += "" + m.merge(equal, 1, Integer::sum) + m.remove(equal) + m.size() + ";";
        return out;
    }

    static String sets(Set<Object> set, Object stored, Object equal) {
        set.add(stored);
        return "" + set.add(equal) + set.contains(equal) + set.size()
                + set.remove(equal) + set.size() + ";";
    }

    static List<Object[]> pairs() {
        List<Object[]> pairs = new ArrayList<>();
        pairs.add(new Object[] {new UUID(1, 2), new UUID(1, 2)});
        pairs.add(new Object[] {UUID.fromString("00000000-0000-0001-0000-000000000002"), new UUID(1, 2)});
        pairs.add(new Object[] {new UUID(1, 2), UUID.fromString("00000000-0000-0001-0000-000000000002")});
        pairs.add(new Object[] {new R(1, "x"), new R(1, "x")});
        pairs.add(new Object[] {List.of(1, "a"), new ArrayList<>(List.of(1, "a"))});
        pairs.add(new Object[] {Set.of(3), new HashSet<>(Set.of(3))});
        pairs.add(new Object[] {Map.entry("k", 1), Map.entry("k", 1)});
        return pairs;
    }

    public static String valueKeys() {
        StringBuilder out = new StringBuilder();
        for (Object[] p : pairs()) {
            out.append(values(new ConcurrentHashMap<>(), p[0], p[1]));
            out.append(values(new Hashtable<>(), p[0], p[1]));
            out.append(values(new WeakHashMap<>(), p[0], p[1]));
            out.append(sets(new CopyOnWriteArraySet<>(), p[0], p[1]));
            out.append(sets(Collections.newSetFromMap(new HashMap<>()), p[0], p[1]));
            out.append(sets(Collections.newSetFromMap(new ConcurrentHashMap<>()), p[0], p[1]));
        }
        return out.toString();
    }

    static String bulk(Set<UUID> set) {
        StringBuilder out = new StringBuilder();
        out.append(set.addAll(List.of(new UUID(1, 2), new UUID(3, 4), new UUID(1, 2))));
        out.append(set.size());
        out.append(set.containsAll(List.of(new UUID(3, 4), new UUID(1, 2))));
        out.append(set.retainAll(Set.of(new UUID(1, 2)))).append(set.size());
        out.append(set.removeAll(List.of(new UUID(1, 2)))).append(set.size()).append(';');
        out.append(set.add(new UUID(5, 6))).append(set.equals(Set.of(new UUID(5, 6))));
        return out.toString();
    }

    public static String bulkOfValues() {
        StringBuilder out = new StringBuilder();
        out.append(bulk(new CopyOnWriteArraySet<>()));
        out.append(bulk(Collections.newSetFromMap(new HashMap<>())));
        out.append(bulk(Collections.newSetFromMap(new ConcurrentHashMap<>())));
        Set<String> strings = Collections.newSetFromMap(new HashMap<>());
        out.append(strings.addAll(List.of("a", "b", "a"))).append(strings.size());
        out.append(strings.removeAll(List.of("a"))).append(strings.size()).append(strings);
        return out.toString();
    }

    public static String subclass() {
        UuidMap map = new UuidMap();
        map.put(new UUID(1, 2), 21);
        return "" + map.total(new UUID(1, 2)) + map.get(new UUID(1, 2)) + map.containsKey(new UUID(3, 4));
    }

    static String mutated(Map<Object, Integer> m) {
        Mutable key = new Mutable(1);
        m.put(key, 1);
        key.h = 2;
        return "" + m.containsKey(key) + m.get(new Mutable(1)) + m.containsKey(new Mutable(2))
                + m.size() + ";";
    }

    public static String mutatedKeys() {
        return mutated(new ConcurrentHashMap<>())
                + mutated(new Hashtable<>())
                + mutated(new WeakHashMap<>());
    }

    static String nullCalls(Map<String, String> m) {
        m.put("a", "1");
        return thrown(() -> m.get(null))
                + thrown(() -> m.containsKey(null))
                + thrown(() -> m.getOrDefault(null, "d"))
                + thrown(() -> m.put(null, "v"))
                + thrown(() -> m.put("b", null))
                + thrown(() -> m.putIfAbsent(null, "v"))
                + thrown(() -> m.remove(null))
                + thrown(() -> m.remove("a", null))
                + thrown(() -> m.replace(null, "v"))
                + thrown(() -> m.replace("a", null))
                + thrown(() -> m.replace("a", "1", null))
                + thrown(() -> m.containsValue(null))
                + thrown(() -> m.keySet().contains(null))
                + m.size();
    }

    public static String nulls() {
        return nullCalls(new ConcurrentHashMap<>()) + nullCalls(new Hashtable<>());
    }

    public static String exceptions() {
        Object bad = new Object() {
            @Override
            public int hashCode() {
                return 3;
            }

            @Override
            public boolean equals(Object o) {
                throw new IllegalStateException("asked");
            }
        };
        Object other = new Object() {
            @Override
            public int hashCode() {
                return 3;
            }

            @Override
            public boolean equals(Object o) {
                throw new IllegalStateException("stored");
            }
        };
        ConcurrentHashMap<Object, Integer> chm = new ConcurrentHashMap<>();
        chm.put(other, 1);
        Hashtable<Object, Integer> table = new Hashtable<>();
        table.put(other, 1);
        return thrown(() -> chm.get(bad)) + thrown(() -> chm.put(bad, 2))
                + thrown(() -> table.get(bad)) + thrown(() -> table.put(bad, 2))
                + chm.size() + table.size();
    }

    /** Two stored keys of one hash: which `equals` runs first follows the bin. */
    public static String sharedHash() {
        Map<K, Integer> m = new Hashtable<>();
        m.put(new K("S", 1, 7), 1);
        m.put(new K("T", 2, 7), 2);
        return "" + m.get(new K("A", 2, 7));
    }

    public static String bigKeys() {
        Map<java.math.BigInteger, Integer> m = new ConcurrentHashMap<>();
        m.put(new java.math.BigInteger("12"), 1);
        return "" + m.get(new java.math.BigInteger("12"));
    }

    record Id(int n) {}

    public static String backingMaps() {
        StringBuilder out = new StringBuilder();
        List<Map<Id, Boolean>> maps = List.of(new HashMap<>(), new ConcurrentHashMap<>());
        for (Map<Id, Boolean> m : maps) {
            Set<Id> set = Collections.newSetFromMap(m);
            set.add(new Id(1));
            set.add(new Id(1));
            set.addAll(List.of(new Id(2), new Id(3)));
            set.remove(new Id(2));
            out.append(m.size()).append(m.containsKey(new Id(1))).append(m.get(new Id(3)));
            out.append(m.containsKey(new Id(2))).append(set.size()).append(';');
        }
        return out.toString();
    }

    static String itself(Set<Id> set) {
        set.add(new Id(1));
        set.add(new Id(2));
        StringBuilder out = new StringBuilder();
        out.append(set.addAll(set)).append(set.containsAll(set)).append(set.equals(set));
        out.append(set.retainAll(set)).append(set.size());
        out.append(set.removeAll(set)).append(set.size()).append(';');
        return out.toString();
    }

    public static String ownArgument() {
        return itself(new CopyOnWriteArraySet<>())
                + itself(Collections.newSetFromMap(new HashMap<>()))
                + itself(Collections.newSetFromMap(new ConcurrentHashMap<>()));
    }

    public static String manyKeys() {
        Map<Id, List<Integer>> grouped = new ConcurrentHashMap<>();
        Hashtable<Id, Integer> table = new Hashtable<>();
        WeakHashMap<Id, Integer> weak = new WeakHashMap<>();
        for (int i = 0; i < 100; i++) {
            grouped.computeIfAbsent(new Id(i % 7), k -> new ArrayList<>()).add(i);
            table.merge(new Id(i % 7), 1, Integer::sum);
            weak.merge(new Id(i % 7), 1, Integer::sum);
        }
        for (int i = 0; i < 7; i += 2) {
            grouped.remove(new Id(i));
            table.remove(new Id(i));
            weak.remove(new Id(i));
        }
        return grouped.size() + " " + grouped.get(new Id(1)).size() + grouped.get(new Id(2))
                + table.size() + table.get(new Id(1)) + table.get(new Id(2))
                + weak.size() + weak.get(new Id(5)) + weak.get(new Id(6));
    }

    static String nullKey() {
        Map<Id, Integer> m = new WeakHashMap<>();
        m.put(new Id(1), 1);
        return "" + m.get(null) + m.put(null, 4) + m.get(null) + m.containsKey(null)
                + m.get(new Id(1)) + m.size() + m.remove(null) + m.size();
    }

    public static String weakNullKey() {
        return nullKey();
    }
}
