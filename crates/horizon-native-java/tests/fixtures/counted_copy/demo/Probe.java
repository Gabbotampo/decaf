package demo;

import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Lists built by a copy constructor over a source the model does not know
 * (issue #745). Each public static method is one row.
 */
@SuppressWarnings({"unchecked", "rawtypes"})
public class Probe {
  static Object FIELD;

  static class CopyList extends ArrayList<Object> {
    CopyList(Collection<?> source) { super(source); }
    int ownSize() { return size(); }
  }

  static class OwnSize extends ArrayList<Object> {
    OwnSize(Collection<?> source) { super(source); }
    @Override public int size() { return 42; }
  }

  static Collection<Object> view(Object... elements) {
    return Collections.synchronizedCollection(new ArrayList<>(Arrays.asList(elements)));
  }

  static Map<String, String> checked() {
    return Collections.checkedMap(new HashMap<>(Map.of("k", "v")), String.class, String.class);
  }

  static Set<Object> grownIdentitySet() {
    Set<Object> set = Collections.newSetFromMap(new IdentityHashMap<>());
    for (int i = 0; i < 20; i++) set.add(new Object());
    return set;
  }

  static Map<Object, Object> grownIdentityMap() {
    Map<Object, Object> map = new IdentityHashMap<>();
    for (int i = 0; i < 20; i++) map.put(new Object(), "v");
    return map;
  }

  static Object pass(Object value) { return value; }

  static int count(Collection<?> collection) { return collection.size(); }

  public static String listNotUsed() {
    return "" + (new ArrayList<>(Collections.synchronizedCollection(new ArrayList<>())) != null);
  }

  public static String identityNotUsed() {
    return "" + (new ArrayList<>(Collections.synchronizedCollection(grownIdentitySet())) != null);
  }

  public static String identityAndPassing() {
    List<Object> c = new ArrayList<>(view("b", "a")); FIELD = pass(c); return (c == c) + " " + (FIELD == c) + " " + (c != null) + " " + (FIELD instanceof List) + " " + c.getClass().getName();
  }

  public static String otherListsNotUsed() {
    return (new LinkedList<>(view("a")) != null) + " " + (new Vector<>(view("a")) != null) + " " + (new CopyOnWriteArrayList<>(view("a")) != null) + " " + (new CopyList(view("a")) != null);
  }

  public static String clearedIsEmpty() {
    List<Object> c = new ArrayList<>(view("b", "a")); c.clear(); int n = 0; for (Object o : c) n++; return c.size() + " " + c.isEmpty() + " " + c + " " + n + " " + c.equals(new ArrayList<>()) + " " + new ArrayList<>(c);
  }

  public static String clearedThenWritten() {
    List<Object> c = new ArrayList<>(view("b", "a")); c.add("z"); c.clear(); c.add("x"); c.addAll(List.of("y")); return c.size() + " " + c.get(0) + " " + c;
  }

  public static String clearedThroughView() {
    List<Object> c = new ArrayList<>(view("b", "a")); Collections.synchronizedList(c).clear(); return "" + c.size();
  }

  public static String clearedLinkedList() {
    LinkedList<Object> c = new LinkedList<>(view("a")); c.clear(); c.push("p"); return c.peek() + " " + c.size();
  }

  public static String clearedVector() {
    Vector<Object> c = new Vector<>(view("a")); c.clear(); return c.size() + " " + c;
  }

  public static String appendedThenCleared() {
    LinkedList<Object> c = new LinkedList<>(view("a")); c.push("p"); c.addFirst("f"); c.addLast("l"); c.offer("o"); c.offerLast("h"); boolean added = c.add("q"); c.clear(); c.add("r"); return added + " " + c.size() + " " + c;
  }

  public static String clearedCopyOnWrite() {
    List<Object> c = new CopyOnWriteArrayList<>(view("a")); c.clear(); return c.size() + " " + c;
  }

  public static String clearedSubclass() {
    CopyList c = new CopyList(view("a")); c.clear(); c.add("q"); return c.ownSize() + " " + c.get(0);
  }

  public static String overridingSubclass() {
    return "" + new OwnSize(view("a")).size();
  }

  public static String listSize() {
    return "" + new ArrayList<>(Collections.synchronizedCollection(new ArrayList<>())).size();
  }

  public static String listGet() {
    List<Object> c = new ArrayList<>(Collections.synchronizedCollection(new ArrayList<Object>(List.of("a")))); return "" + c.get(0);
  }

  public static String hashSetSource() {
    Set<Object> set = new HashSet<>(); for (int i = 0; i < 20; i++) set.add(new Object()); return "" + new ArrayList<>(Collections.synchronizedCollection(set)).size();
  }

  public static String checkedSize() {
    return "" + new ArrayList<>(Collections.checkedCollection(new ArrayList<String>(), String.class)).size();
  }

  public static String identityKeySet() {
    return "" + new ArrayList<>(grownIdentityMap().keySet()).size();
  }

  public static String identityValues() {
    return "" + new ArrayList<>(grownIdentityMap().values()).size();
  }

  public static String identitySyncSize() {
    return "" + new ArrayList<>(Collections.synchronizedCollection(grownIdentitySet())).size();
  }

  public static String identitySyncToArray() {
    return "" + Collections.synchronizedCollection(grownIdentitySet()).toArray().length;
  }

  public static String identitySyncAddAll() {
    List<Object> c = new ArrayList<>(); c.addAll(Collections.synchronizedCollection(grownIdentitySet())); return "" + c.size();
  }

  public static String linkedSize() {
    return "" + new LinkedList<>(view("a")).size();
  }

  public static String linkedPeek() {
    return "" + new LinkedList<>(view("a")).peek();
  }

  public static String vectorElement() {
    return "" + new Vector<>(view("a")).elementAt(0);
  }

  public static String vectorCapacity() {
    return "" + new Vector<>(view("a", "b")).capacity();
  }

  public static String copyOnWriteSize() {
    return "" + new CopyOnWriteArrayList<>(view("a")).size();
  }

  public static String subclassSize() {
    return "" + new CopyList(view("a")).size();
  }

  public static String subclassOwnRead() {
    return "" + new CopyList(view("a")).ownSize();
  }

  public static String isEmpty() {
    List<Object> c = new ArrayList<>(view("b", "a")); return "" + c.isEmpty();
  }

  public static String forEachLoop() {
    List<Object> c = new ArrayList<>(view("b", "a")); String s = ""; for (Object o : c) s += o; return s;
  }

  public static String forEachCall() {
    List<Object> c = new ArrayList<>(view("b", "a")); StringBuilder s = new StringBuilder(); c.forEach(s::append); return s.toString();
  }

  public static String stream() {
    List<Object> c = new ArrayList<>(view("b", "a")); return "" + c.stream().count();
  }

  public static String contains() {
    List<Object> c = new ArrayList<>(view("b", "a")); return "" + c.contains("a");
  }

  public static String toStringOf() {
    List<Object> c = new ArrayList<>(view("b", "a")); return c.toString();
  }

  public static String hashCodeOf() {
    List<Object> c = new ArrayList<>(view("b", "a")); return "" + c.hashCode();
  }

  public static String equalsOf() {
    List<Object> c = new ArrayList<>(view("b", "a")); return "" + c.equals(new ArrayList<>());
  }

  public static String removeElement() {
    List<Object> c = new ArrayList<>(view("b", "a")); return "" + c.remove("a");
  }

  public static String setAt() {
    List<Object> c = new ArrayList<>(view("b", "a")); c.set(0, "z"); return "" + c.get(0);
  }

  public static String addAt() {
    List<Object> c = new ArrayList<>(view("b", "a")); c.add(0, "z"); return "" + c.get(0);
  }

  public static String subList() {
    List<Object> c = new ArrayList<>(view("b", "a")); return "" + c.subList(0, 1).size();
  }

  public static String catchesIndex() {
    List<Object> c = new ArrayList<>(view("b", "a")); try { c.get(0); return "element"; } catch (IndexOutOfBoundsException e) { return "empty"; }
  }

  public static String addThenSize() {
    List<Object> c = new ArrayList<>(view("b", "a")); c.add("z"); return "" + c.size();
  }

  public static String addThenGet() {
    List<Object> c = new ArrayList<>(view("b", "a")); c.add("z"); return "" + c.get(0);
  }

  public static String viewOfCopy() {
    List<Object> c = new ArrayList<>(view("b", "a")); return "" + Collections.synchronizedList(c).size();
  }

  public static String readByJarCode() {
    List<Object> c = new ArrayList<>(view("b", "a")); return "" + count(c);
  }

  public static String hashSetCopy() {
    return "" + new HashSet<>(view("a")).size();
  }

  public static String treeSetCopy() {
    return "" + new TreeSet<>(view("a")).size();
  }

  public static String arrayDequeCopy() {
    return "" + new ArrayDeque<>(view("a")).size();
  }

  public static String priorityQueueCopy() {
    return "" + new PriorityQueue<>(view("a")).size();
  }

  public static String hashMapCopy() {
    return "" + new HashMap<>(checked()).size();
  }

  public static String treeMapCopy() {
    return "" + new TreeMap<>(checked()).size();
  }

  public static String addAllInto() {
    List<Object> c = new ArrayList<>(List.of("q")); c.addAll(view("a")); return "" + c.size();
  }

  public static String putAllInto() {
    Map<String, String> c = new HashMap<>(); c.putAll(checked()); return "" + c.size();
  }

  public static String copyOfCopy() {
    List<Object> c = new ArrayList<>(view("b", "a")); return "" + new ArrayList<>(c).size();
  }

  public static String addCopyTo() {
    List<Object> c = new ArrayList<>(view("b", "a")); List<Object> d = new ArrayList<>(); d.addAll(c); return "" + d.size();
  }

  public static String setOfCopy() {
    List<Object> c = new ArrayList<>(view("b", "a")); return "" + new HashSet<>(c).size();
  }

  static final String[] NAMES = {
    "listNotUsed",
    "identityNotUsed",
    "identityAndPassing",
    "otherListsNotUsed",
    "clearedIsEmpty",
    "clearedThenWritten",
    "clearedThroughView",
    "clearedLinkedList",
    "clearedVector",
    "appendedThenCleared",
    "clearedCopyOnWrite",
    "clearedSubclass",
    "overridingSubclass",
    "listSize",
    "listGet",
    "hashSetSource",
    "checkedSize",
    "identityKeySet",
    "identityValues",
    "identitySyncSize",
    "identitySyncToArray",
    "identitySyncAddAll",
    "linkedSize",
    "linkedPeek",
    "vectorElement",
    "vectorCapacity",
    "copyOnWriteSize",
    "subclassSize",
    "subclassOwnRead",
    "isEmpty",
    "forEachLoop",
    "forEachCall",
    "stream",
    "contains",
    "toStringOf",
    "hashCodeOf",
    "equalsOf",
    "removeElement",
    "setAt",
    "addAt",
    "subList",
    "catchesIndex",
    "addThenSize",
    "addThenGet",
    "viewOfCopy",
    "readByJarCode",
    "hashSetCopy",
    "treeSetCopy",
    "arrayDequeCopy",
    "priorityQueueCopy",
    "hashMapCopy",
    "treeMapCopy",
    "addAllInto",
    "putAllInto",
    "copyOfCopy",
    "addCopyTo",
    "setOfCopy"
  };

  public static void main(String[] args) throws Exception {
    for (String name : NAMES) {
      System.out.println(name + "=" + Probe.class.getMethod(name).invoke(null));
    }
  }
}
