package demo;

import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.objects.Object2ObjectAVLTreeMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectArrayMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArraySet;
import it.unimi.dsi.fastutil.objects.ObjectLinkedOpenHashSet;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import it.unimi.dsi.fastutil.objects.ObjectRBTreeSet;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import java.util.*;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.ToIntFunction;
import java.util.stream.StreamSupport;

/**
 * Each method answers one string. {@code java25.txt} is what JDK 25 prints for
 * them with fastutil 8.5.18 on the class path.
 */
public class Probe {
    static final String[] KEYS = {"bb", "a", "zz", "q", "mm"};

    static <M extends Map<String, Integer>> M fill(M map) {
        for (String key : KEYS) {
            map.put(key, key.length());
        }
        return map;
    }

    static <S extends Set<String>> S fill(S set) {
        for (String key : KEYS) {
            set.add(key);
        }
        return set;
    }

    static Map<String, Integer> open() {
        return fill(new Object2ObjectOpenHashMap<String, Integer>());
    }

    static Set<String> openSet() {
        return fill(new ObjectOpenHashSet<String>());
    }

    static String walk(Collection<?> items) {
        StringBuilder text = new StringBuilder();
        for (Object item : items) {
            text.append(item).append(',');
        }
        return text.toString();
    }

    public static String keySet() {
        return walk(open().keySet());
    }

    public static String values() {
        return walk(open().values());
    }

    public static String entrySet() {
        String text = ""; for (Map.Entry<String, Integer> e : open().entrySet()) { text += e.getKey() + ","; } return text;
    }

    public static String concreteKeySet() {
        Object2ObjectOpenHashMap<String, Integer> m = fill(new Object2ObjectOpenHashMap<String, Integer>()); return walk(m.keySet());
    }

    public static String forEach() {
        StringBuilder text = new StringBuilder(); open().forEach((k, v) -> text.append(k)); return text.toString();
    }

    public static String keyForEach() {
        StringBuilder text = new StringBuilder(); open().keySet().forEach(text::append); return text.toString();
    }

    public static String toText() {
        return open().toString();
    }

    public static String concat() {
        return "" + open();
    }

    public static String concatKeys() {
        return "" + open().keySet();
    }

    public static String valueOf() {
        return String.valueOf(open());
    }

    public static String nestedText() {
        return List.of(openSet()).toString();
    }

    public static String stream() {
        return String.join(",", open().keySet().stream().toList());
    }

    public static String toArray() {
        return Arrays.toString(open().keySet().toArray());
    }

    public static String arrayList() {
        return new ArrayList<>(open().keySet()).toString();
    }

    public static String linkedCopy() {
        return new LinkedHashMap<>(open()).toString();
    }

    public static String copyOf() {
        return List.copyOf(openSet()).toString();
    }

    public static String addAll() {
        List<String> list = new ArrayList<>(); list.addAll(openSet()); return list.toString();
    }

    public static String putAll() {
        Map<String, Integer> m = new LinkedHashMap<>(); m.putAll(open()); return walk(m.keySet());
    }

    public static String joined() {
        return String.join(",", openSet());
    }

    public static String removeIf() {
        StringBuilder text = new StringBuilder(); openSet().removeIf(k -> { text.append(k); return false; }); return text.toString();
    }

    public static String unmodifiable() {
        return walk(Collections.unmodifiableMap(open()).keySet());
    }

    public static String wrappedSet() {
        return walk(Collections.unmodifiableSet(openSet()));
    }

    public static String boundForEach() {
        StringBuilder text = new StringBuilder(); Consumer<BiConsumer<String, Integer>> each = open()::forEach; each.accept((k, v) -> text.append(k)); return text.toString();
    }

    public static String boundAddAll() {
        List<String> list = new ArrayList<>(); Consumer<Collection<String>> add = list::addAll; add.accept(openSet()); return list.toString();
    }

    public static String set() {
        return walk(openSet());
    }

    public static String setIterator() {
        return openSet().iterator().next();
    }

    public static String reduceFirst() {
        return openSet().stream().reduce((x, y) -> x).get();
    }

    public static String spliteratorFirst() {
        return StreamSupport.stream(openSet().spliterator(), false).findFirst().get();
    }

    public static String rbTreeSet() {
        return walk(fill(new ObjectRBTreeSet<String>()));
    }

    public static String avlTreeMap() {
        return walk(fill(new Object2ObjectAVLTreeMap<String, Integer>()).keySet());
    }

    // Identity hashes: Java's order differs from run to run. Only counted.
    public static String referenceMap() {
        return walk(fill(new Reference2ObjectOpenHashMap<String, Integer>()).keySet());
    }

    public static String intSet() {
        Set<Integer> s = new IntOpenHashSet(); s.add(40); s.add(7); s.add(1000); s.add(3); return walk(s);
    }

    public static String twoEntries() {
        Set<String> s = new ObjectOpenHashSet<>(); s.add("zz"); s.add("q"); return walk(s);
    }

    public static String reads() {
        Map<String, Integer> m = open(); return m.size() + " " + m.get("a") + " " + m.containsKey("zz") + " " + m.getOrDefault("x", 7) + " " + m.containsValue(2) + " " + m.isEmpty();
    }

    public static String writes() {
        Map<String, Integer> m = open(); m.put("x", 1); m.putIfAbsent("y", 2); m.remove("bb"); return m.size() + " " + m.get("a") + " " + m.get("y");
    }

    public static String membership() {
        Set<String> s = openSet(); return s.contains("q") + " " + s.containsAll(List.of("a", "mm")) + " " + s.equals(openSet()) + " " + s.add("a") + " " + s.remove("zz") + " " + s.size();
    }

    public static String held() {
        List<Set<String>> list = new ArrayList<>(); list.add(openSet()); Map<String, Set<String>> m = new HashMap<>(); m.put("k", openSet()); return list.size() + " " + m.get("k").size() + " " + Objects.requireNonNull(openSet()).size();
    }

    public static String keyMembership() {
        Map<String, Integer> m = open(); return m.keySet().contains("q") + " " + m.values().size() + " " + m.entrySet().size();
    }

    public static String sorted() {
        return new TreeSet<>(openSet()).toString();
    }

    public static String oneEntry() {
        Set<String> s = new ObjectOpenHashSet<>(); s.add("q"); Map<String, Integer> m = new Object2ObjectOpenHashMap<>(); m.put("k", 1); return walk(s) + walk(m.keySet());
    }

    public static String empty() {
        Set<String> s = new ObjectOpenHashSet<>(); s.add("q"); s.remove("q"); Map<String, Integer> m = new Object2ObjectOpenHashMap<>(); return "[" + walk(s) + walk(m.keySet()) + "]";
    }

    public static String linkedMap() {
        Map<String, Integer> m = fill(new Object2ObjectLinkedOpenHashMap<String, Integer>()); return walk(m.keySet()) + walk(m.values()) + new ArrayList<>(m.keySet());
    }

    public static String arrayMap() {
        Map<String, Integer> m = fill(new Object2ObjectArrayMap<String, Integer>()); return walk(m.keySet()) + walk(m.values());
    }

    public static String linkedSet() {
        Set<String> s = fill(new ObjectLinkedOpenHashSet<String>()); return walk(s) + List.copyOf(s);
    }

    public static String arraySet() {
        Set<String> s = fill(new ObjectArraySet<String>()); return walk(s) + new ArrayList<>(s);
    }

    // An order read in a callback leaves the values around it as they were.
    public static String afterCallback() {
        List<String> list = new ArrayList<>(); Consumer<Collection<String>> add = list::addAll; add.accept(openSet()); return list.size() + " " + list.contains("a");
    }

    public static String afterConstructorReference() {
        Function<Collection<String>, List<String>> copy = ArrayList::new; int size = 5; List<String> list = copy.apply(openSet()); return list.size() + " " + size + " " + list.contains("zz");
    }

    public static String insideCompute() {
        Set<String> s = openSet(); Map<String, Integer> totals = new HashMap<>(); int total = totals.computeIfAbsent("k", k -> { int sum = 0; for (String item : s) { sum += item.length(); } return sum; }); return total + " " + totals.containsKey("k") + " " + totals.get("k") + " " + s.size();
    }

    static final class Sizer implements ToIntFunction<Set<String>> {
        public int applyAsInt(Set<String> s) {
            return s.size();
        }
    }

    // The target behind the interface is a jar method, or reads no order.
    public static String behindInterface() {
        ToIntFunction<Set<String>> lambda = s -> s.size(); ToIntFunction<Set<String>> object = new Sizer(); ToIntFunction<Set<String>> reference = Set::size; Comparator<Set<String>> bySize = (a, b) -> Integer.compare(a.size(), b.size()); return lambda.applyAsInt(openSet()) + " " + object.applyAsInt(openSet()) + " " + reference.applyAsInt(openSet()) + " " + bySize.compare(openSet(), openSet());
    }

    public static String storedOrLookedUp() {
        Set<String> s = openSet(); Set<String> other = Optional.<Set<String>>empty().orElse(s); Map<String, Set<String>> m = new HashMap<>(); m.put("k", other); m.replace("k", s); List<Set<String>> l = new ArrayList<>(); l.add(s); return other.size() + " " + m.get("k").size() + " " + l.indexOf(s) + " " + l.lastIndexOf(s);
    }

    public static void main(String[] args) throws Exception {
        System.out.println("afterCallback=" + afterCallback());
        System.out.println("afterConstructorReference=" + afterConstructorReference());
        System.out.println("insideCompute=" + insideCompute());
        System.out.println("behindInterface=" + behindInterface());
        System.out.println("storedOrLookedUp=" + storedOrLookedUp());
        System.out.println("keySet=" + keySet());
        System.out.println("values=" + values());
        System.out.println("entrySet=" + entrySet());
        System.out.println("concreteKeySet=" + concreteKeySet());
        System.out.println("forEach=" + forEach());
        System.out.println("keyForEach=" + keyForEach());
        System.out.println("toText=" + toText());
        System.out.println("concat=" + concat());
        System.out.println("concatKeys=" + concatKeys());
        System.out.println("valueOf=" + valueOf());
        System.out.println("nestedText=" + nestedText());
        System.out.println("stream=" + stream());
        System.out.println("toArray=" + toArray());
        System.out.println("arrayList=" + arrayList());
        System.out.println("linkedCopy=" + linkedCopy());
        System.out.println("copyOf=" + copyOf());
        System.out.println("addAll=" + addAll());
        System.out.println("putAll=" + putAll());
        System.out.println("joined=" + joined());
        System.out.println("removeIf=" + removeIf());
        System.out.println("unmodifiable=" + unmodifiable());
        System.out.println("wrappedSet=" + wrappedSet());
        System.out.println("boundForEach=" + boundForEach());
        System.out.println("boundAddAll=" + boundAddAll());
        System.out.println("set=" + set());
        System.out.println("setIterator=" + setIterator());
        System.out.println("reduceFirst=" + reduceFirst());
        System.out.println("spliteratorFirst=" + spliteratorFirst());
        System.out.println("rbTreeSet=" + rbTreeSet());
        System.out.println("avlTreeMap=" + avlTreeMap());
        System.out.println("referenceMap=" + referenceMap());
        System.out.println("intSet=" + intSet());
        System.out.println("twoEntries=" + twoEntries());
        System.out.println("reads=" + reads());
        System.out.println("writes=" + writes());
        System.out.println("membership=" + membership());
        System.out.println("held=" + held());
        System.out.println("keyMembership=" + keyMembership());
        System.out.println("sorted=" + sorted());
        System.out.println("oneEntry=" + oneEntry());
        System.out.println("empty=" + empty());
        System.out.println("linkedMap=" + linkedMap());
        System.out.println("arrayMap=" + arrayMap());
        System.out.println("linkedSet=" + linkedSet());
        System.out.println("arraySet=" + arraySet());
    }
}
