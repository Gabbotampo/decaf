package demo;

import it.unimi.dsi.fastutil.ints.Int2ObjectAVLTreeMap;
import it.unimi.dsi.fastutil.ints.IntRBTreeSet;
import it.unimi.dsi.fastutil.objects.Object2ObjectAVLTreeMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectArrayMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArraySet;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import it.unimi.dsi.fastutil.objects.ObjectRBTreeSet;
import java.util.*;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * Each method answers one string. A method whose name starts with {@code same}
 * takes nothing that the order picks; every other one does.
 * {@code picks.txt} is what JDK 25 prints for them with fastutil 8.5.18.
 */
public class Picks {
    static final String[] KEYS = {"bb", "a", "zz", "q", "mm"};

    static <S extends Set<String>> S fill(S set) {
        for (String key : KEYS) {
            set.add(key);
        }
        return set;
    }

    static <M extends Map<String, Integer>> M fill(M map) {
        for (String key : KEYS) {
            map.put(key, key.length());
        }
        return map;
    }

    static ObjectRBTreeSet<String> tree() {
        return fill(new ObjectRBTreeSet<String>());
    }

    static Object2ObjectAVLTreeMap<String, Integer> treeMap() {
        return fill(new Object2ObjectAVLTreeMap<String, Integer>());
    }

    static Set<String> open() {
        return fill(new ObjectOpenHashSet<String>());
    }

    static IntRBTreeSet ints() {
        IntRBTreeSet set = new IntRBTreeSet(); set.add(40); set.add(7); set.add(1000); return set;
    }

    static Int2ObjectAVLTreeMap<String> intMap() {
        Int2ObjectAVLTreeMap<String> map = new Int2ObjectAVLTreeMap<String>(); map.put(40, "a"); map.put(7, "b"); return map;
    }

    public static String first() {
        return "" + tree().first();
    }

    public static String last() {
        return "" + tree().last();
    }

    public static String getFirst() {
        return "" + tree().getFirst();
    }

    public static String getLast() {
        return "" + tree().getLast();
    }

    public static String removeFirst() {
        return "" + tree().removeFirst();
    }

    public static String removeLast() {
        return "" + tree().removeLast();
    }

    // The element is not taken out of the host's set, so its size is not known.
    public static String sizeAfterRemove() {
        ObjectRBTreeSet<String> set = tree(); set.removeFirst(); return "" + set.size();
    }

    public static String sizeAfterBoundRemove() {
        ObjectRBTreeSet<String> set = tree(); Supplier<String> remove = set::removeFirst; remove.get(); return "" + set.size();
    }

    public static String sizeAfterViewRemove() {
        Map<String, Integer> map = treeMap(); SequencedCollection<String> keys = (SequencedCollection<String>) map.keySet(); keys.removeFirst(); return "" + map.size();
    }

    public static String firstKey() {
        return "" + treeMap().firstKey();
    }

    public static String lastKey() {
        return "" + treeMap().lastKey();
    }

    public static String firstEntry() {
        return "" + treeMap().firstEntry().getKey();
    }

    public static String lastEntry() {
        return "" + treeMap().lastEntry().getKey();
    }

    public static String pollFirstEntry() {
        return "" + treeMap().pollFirstEntry().getKey();
    }

    public static String pollLastEntry() {
        return "" + treeMap().pollLastEntry().getKey();
    }

    // A view of a tree map, which the host holds as a linked set.
    public static String viewGetFirst() {
        Map<String, Integer> map = treeMap(); SequencedCollection<String> keys = (SequencedCollection<String>) map.keySet(); return "" + keys.getFirst();
    }

    public static String viewRemoveFirst() {
        Map<String, Integer> map = treeMap(); SequencedCollection<String> keys = (SequencedCollection<String>) map.keySet(); return "" + keys.removeFirst();
    }

    public static String wrappedFirst() {
        return "" + Collections.unmodifiableSortedSet(tree()).first();
    }

    public static String firstInt() {
        return "" + ints().firstInt();
    }

    public static String lastInt() {
        return "" + ints().lastInt();
    }

    public static String firstIntKey() {
        return "" + intMap().firstIntKey();
    }

    public static String lastIntKey() {
        return "" + intMap().lastIntKey();
    }

    public static String boundFirst() {
        Supplier<String> first = tree()::first; return "" + first.get();
    }

    public static String unboundFirst() {
        Function<SortedSet<String>, String> first = SortedSet::first; return "" + first.apply(tree());
    }

    // Through the JDK's interfaces.
    public static String sequencedFirst() {
        SequencedCollection<String> set = tree(); return "" + set.getFirst();
    }

    public static String sequencedRemoveLast() {
        SequencedCollection<String> set = tree(); return "" + set.removeLast();
    }

    public static String sortedMapFirstKey() {
        SortedMap<String, Integer> map = treeMap(); return "" + map.firstKey();
    }

    public static String sequencedFirstEntry() {
        SequencedMap<String, Integer> map = treeMap(); return "" + map.firstEntry().getKey();
    }

    public static String sequencedPollFirstEntry() {
        SequencedMap<String, Integer> map = treeMap(); return "" + map.pollFirstEntry().getKey();
    }

    public static String findFirst() {
        return open().stream().findFirst().get();
    }

    public static String findAny() {
        return open().stream().findAny().get();
    }

    // Java may answer any element. Only counted.
    public static String parallelFindAny() {
        return "" + open().parallelStream().findAny().isPresent() + open().parallelStream().findAny().get();
    }

    public static String stagedFindFirst() {
        return open().stream().filter(k -> k.length() > 0).map(k -> k + "!").findFirst().get();
    }

    public static String entryFindFirst() {
        return fill(new Object2ObjectOpenHashMap<String, Integer>()).entrySet().stream().findFirst().get().getKey();
    }

    public static String intFindFirst() {
        return "" + open().stream().mapToInt(String::length).findFirst().getAsInt();
    }

    public static String flatFindFirst() {
        return Stream.of("x").flatMap(x -> open().stream()).findFirst().get();
    }

    public static String flatOuterFindFirst() {
        return open().stream().flatMap(Stream::of).findFirst().get();
    }

    public static String concatFindFirst() {
        return Stream.concat(open().stream(), Stream.of("x")).findFirst().get();
    }

    public static String concatStagedFindFirst() {
        return Stream.concat(open().stream().map(k -> k + "!"), Stream.of("x")).findFirst().get();
    }

    public static String lateFindFirst() {
        Set<String> set = new ObjectOpenHashSet<>(); set.add("q"); Stream<String> stream = set.stream(); fill(set); return stream.findFirst().get();
    }

    public static String boundFindFirst() {
        Supplier<Optional<String>> find = open().stream()::findFirst; return find.get().get();
    }

    public static String unboundFindFirst() {
        Function<Stream<String>, Optional<String>> find = Stream::findFirst; return find.apply(open().stream()).get();
    }

    // One entry has no order.
    public static String sameOneEntry() {
        Set<String> open = new ObjectOpenHashSet<>(); open.add("k"); return open.stream().findFirst().get() + open.stream().findAny().get();
    }

    public static String sameEmpty() {
        Set<String> set = new ObjectOpenHashSet<>(); set.add("q"); set.remove("q"); return "" + set.stream().findFirst().isPresent();
    }

    public static String sameArraySet() {
        Map<String, Integer> map = fill(new Object2ObjectArrayMap<String, Integer>()); return fill(new ObjectArraySet<String>()).stream().findFirst().get() + map.keySet().stream().findAny().get();
    }

    public static String sameLinkedMap() {
        Map<String, Integer> map = fill(new Object2ObjectLinkedOpenHashMap<String, Integer>()); return map.keySet().stream().findFirst().get();
    }

    public static void main(String[] args) throws Exception {
        for (var method : Picks.class.getDeclaredMethods()) {
            if (method.getParameterCount() == 0 && method.getReturnType() == String.class
                    && java.lang.reflect.Modifier.isPublic(method.getModifiers())) {
                System.out.println(method.getName() + "=" + method.invoke(null));
            }
        }
    }
}
