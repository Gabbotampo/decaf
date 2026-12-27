package demo;

import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;

/** The bounded and concurrent queues, one row per method without arguments. */
public class Probe {
    record R(int id) {}

    /** Equal by `id`, and says which side `equals` ran on. */
    static final class Side {
        static final StringBuilder LOG = new StringBuilder();
        final String name;
        final int id;
        Side(String name, int id) { this.name = name; this.id = id; }
        @Override public boolean equals(Object other) {
            LOG.append(name).append('.').append(((Side) other).name).append(' ');
            return ((Side) other).id == id;
        }
        @Override public int hashCode() { return id; }
        @Override public String toString() { return name; }
    }

    /** Keeps the newest elements: `add` drops the head of a full queue. */
    static class Newest<E> extends ArrayBlockingQueue<E> {
        Newest(int size) { super(size); }
        @Override public boolean add(E e) {
            while (remainingCapacity() == 0) poll();
            return super.add(e);
        }
    }

    static class Doubling extends LinkedBlockingDeque<String> {
        @Override public boolean offerLast(String e) { return super.offerLast(e + e); }
    }

    interface Call { Object run() throws Exception; }

    static String of(Call call) {
        try {
            return String.valueOf(call.run());
        } catch (Throwable t) {
            return t.getClass().getName() + ": " + t.getMessage();
        }
    }

    static BlockingQueue<Object> array(int n) { return new ArrayBlockingQueue<>(n); }
    static BlockingQueue<Object> linked(int n) { return new LinkedBlockingQueue<>(n); }
    static BlockingDeque<Object> deque(int n) { return new LinkedBlockingDeque<>(n); }

    static List<BlockingQueue<Object>> bounded(int n) { return List.of(array(n), linked(n), deque(n)); }

    static List<Queue<Object>> every() {
        return List.of(array(9), linked(9), deque(9), new ConcurrentLinkedQueue<>(), new ConcurrentLinkedDeque<>());
    }

    public static String capacities() {
        StringBuilder out = new StringBuilder();
        for (int n : new int[] {1, 0, -1}) {
            out.append(of(() -> array(n))).append(of(() -> linked(n))).append(of(() -> deque(n))).append(' ');
        }
        return out.toString();
    }

    public static String room() {
        StringBuilder out = new StringBuilder();
        for (BlockingQueue<Object> q : bounded(3)) {
            out.append(q.remainingCapacity());
            q.add("a");
            q.offer("b");
            out.append(q.remainingCapacity()).append(q.size());
            q.poll();
            out.append(q.remainingCapacity()).append(q).append(' ');
        }
        return out.append(new LinkedBlockingQueue<>().remainingCapacity())
            .append(new LinkedBlockingDeque<>(List.of("a")).remainingCapacity()).toString();
    }

    public static String fullQueues() {
        StringBuilder out = new StringBuilder();
        for (BlockingQueue<Object> q : bounded(1)) {
            q.add("a");
            out.append(of(() -> q.add("b"))).append(' ').append(of(() -> q.offer("b"))).append(' ')
                .append(of(() -> q.offer("b", 0, TimeUnit.SECONDS))).append(' ')
                .append(of(() -> q.addAll(List.of("b", "c")))).append(q).append('|');
        }
        return out.toString();
    }

    public static String fullDeque() {
        BlockingDeque<Object> q = deque(1);
        q.addFirst("a");
        return of(() -> { q.addFirst("b"); return 1; }) + of(() -> { q.addLast("b"); return 1; })
            + of(() -> { q.push("b"); return 1; }) + of(() -> q.offerFirst("b")) + of(() -> q.offerLast("b"))
            + of(() -> q.offerFirst("b", -1, TimeUnit.DAYS)) + q;
    }

    public static String nulls() {
        StringBuilder out = new StringBuilder();
        for (Queue<Object> q : every()) {
            q.add("a");
            out.append(of(() -> q.add(null))).append(of(() -> q.offer(null))).append(of(() -> q.contains(null)))
                .append(of(() -> q.remove(null))).append(of(() -> q.addAll(null))).append(of(() -> q.removeAll(null)))
                .append(of(() -> q.retainAll(null))).append(of(() -> q.containsAll(null)))
                .append(of(() -> q.removeIf(null))).append(of(() -> q.addAll(q)))
                .append(of(() -> q.addAll(Arrays.asList("b", null, "c")))).append(q).append('|');
        }
        return out.toString();
    }

    public static String nullUnits() {
        StringBuilder out = new StringBuilder();
        for (BlockingQueue<Object> q : bounded(1)) {
            out.append(of(() -> q.offer("a", 1, null))).append(of(() -> q.offer(null, 1, null)));
            q.add("a");
            out.append(of(() -> q.poll(1, null))).append(q).append('|');
        }
        return out.toString();
    }

    public static String built() {
        List<Object> some = Arrays.asList("a", "b", null, "c");
        return of(() -> new ArrayBlockingQueue<>(2, false, List.of("a", "b"))) + of(() -> new ArrayBlockingQueue<>(1, false, some))
            + of(() -> new ArrayBlockingQueue<>(2, false, some)) + of(() -> new ArrayBlockingQueue<>(2, true, null))
            + of(() -> new ArrayBlockingQueue<>(0, true, null)) + of(() -> new LinkedBlockingQueue<>(some))
            + of(() -> new LinkedBlockingQueue<>((Collection<Object>) null)) + of(() -> new LinkedBlockingDeque<>(some))
            + of(() -> new LinkedBlockingDeque<>(List.of("a", "b"))) + of(() -> new ConcurrentLinkedQueue<>(some))
            + of(() -> new ConcurrentLinkedQueue<>(List.of("x"))) + of(() -> new ConcurrentLinkedDeque<>((Collection<Object>) null));
    }

    public static String ends() {
        StringBuilder out = new StringBuilder();
        for (Queue<Object> q : every()) {
            out.append(q.poll()).append(q.peek()).append(of(q::remove)).append(of(q::element));
            q.addAll(List.of("a", "b", "c"));
            out.append(q.peek()).append(q.element()).append(q.poll()).append(q.remove()).append(q.size()).append(q.isEmpty());
            q.clear();
            out.append(q).append(q.isEmpty()).append('|');
        }
        return out.toString();
    }

    public static String bothEnds() {
        StringBuilder out = new StringBuilder();
        for (Deque<Object> q : List.<Deque<Object>>of(deque(9), new ConcurrentLinkedDeque<>())) {
            out.append(q.pollFirst()).append(q.pollLast()).append(q.peekFirst()).append(q.peekLast())
                .append(of(q::removeFirst)).append(of(q::removeLast)).append(of(q::getFirst)).append(of(q::getLast)).append(of(q::pop));
            q.addLast("c");
            q.addFirst("b");
            q.push("a");
            out.append(q.offerLast("d")).append(q.offerFirst("z")).append(q).append(q.getFirst()).append(q.getLast())
                .append(q.peekLast()).append(q.pollLast()).append(q.removeLast()).append(q.pop()).append(q.removeFirst()).append(q).append('|');
        }
        return out.toString();
    }

    public static String waiting() throws Exception {
        StringBuilder out = new StringBuilder();
        for (BlockingQueue<Object> q : bounded(2)) {
            q.put("a");
            out.append(q.offer("b", 1, TimeUnit.SECONDS)).append(q.take()).append(q.poll(1, TimeUnit.SECONDS))
                .append(q.poll(0, TimeUnit.SECONDS)).append(q.poll(-1, TimeUnit.SECONDS)).append(q);
        }
        BlockingDeque<Object> d = deque(2);
        d.putFirst("b");
        d.putLast("c");
        return out.append(d.takeLast()).append(d.takeFirst()).append(d.pollLast(0, TimeUnit.SECONDS)).toString();
    }

    public static String equalRecords() {
        StringBuilder out = new StringBuilder();
        for (Queue<Object> q : every()) {
            q.addAll(List.of(new R(1), new R(2), new R(1), new R(3)));
            out.append(q.contains(new R(2))).append(q.contains(new R(9))).append(q.remove(new R(1))).append(q.remove(new R(9)))
                .append(q.containsAll(List.of(new R(1), new R(3)))).append(q)
                .append(q.removeAll(List.of(new R(2)))).append(q.retainAll(List.of(new R(3)))).append(q).append('|');
        }
        return out.toString();
    }

    public static String whichSide() {
        StringBuilder out = new StringBuilder();
        for (Queue<Object> q : every()) {
            Side.LOG.setLength(0);
            q.addAll(List.of(new Side("a", 1), new Side("b", 2), new Side("c", 1)));
            q.contains(new Side("x", 2));
            q.remove(new Side("y", 2));
            if (q instanceof Deque<Object> d) {
                d.removeLastOccurrence(new Side("z", 1));
            }
            out.append(Side.LOG).append(q).append('|');
        }
        return out.toString();
    }

    public static String drained() {
        StringBuilder out = new StringBuilder();
        for (BlockingQueue<Object> q : bounded(5)) {
            q.addAll(List.of("a", "b", "c", "d"));
            List<Object> to = new ArrayList<>(List.of("x"));
            BlockingQueue<Object> small = array(2);
            out.append(q.drainTo(to, 1)).append(q.drainTo(to, 0)).append(q.drainTo(to, -1)).append(to).append(q)
                .append(of(() -> q.drainTo(small))).append(small).append(q).append(q.drainTo(to)).append(to)
                .append(of(() -> q.drainTo(q))).append(of(() -> q.drainTo(null))).append('|');
        }
        return out.toString();
    }

    public static String removedIf() {
        StringBuilder out = new StringBuilder();
        for (Queue<Object> q : every()) {
            q.addAll(List.of("a", "bb", "c", "dd"));
            out.append(q.removeIf(e -> { out.append(q.size()); return ((String) e).length() == 1; })).append(q)
                .append(q.removeIf(e -> false));
            out.append(of(() -> q.removeIf(e -> { if (e.equals("dd")) throw new IllegalStateException("stop"); return true; })))
                .append(q).append('|');
        }
        return out.toString();
    }

    public static String subclasses() {
        Newest<String> newest = new Newest<>(2);
        for (String s : new String[] {"a", "b", "c"}) newest.add(s);
        return newest + "" + newest.offer("d") + newest.remainingCapacity() + newest.contains("c");
    }

    public static String byPriority() {
        PriorityBlockingQueue<Integer> q = new PriorityBlockingQueue<>(List.of(3, 1, 2));
        q.add(0);
        q.offer(5);
        String out = q.peek() + "" + q.size() + q.contains(5) + q.remove(5);
        while (!q.isEmpty()) out += q.poll();
        PriorityBlockingQueue<String> down = new PriorityBlockingQueue<>(4, Comparator.reverseOrder());
        down.addAll(List.of("a", "c", "b"));
        return out + down.poll() + down + of(() -> down.add(null)) + of(() -> new PriorityBlockingQueue<>(0))
            + of(() -> down.addAll(down)) + down.poll() + down.poll() + down.poll();
    }

    public static String byPriorityOnly() throws Exception {
        PriorityBlockingQueue<Integer> q = new PriorityBlockingQueue<>();
        q.put(3);
        q.addAll(List.of(1, 2, 0));
        List<Integer> to = new ArrayList<>();
        return q.take() + "" + q.remainingCapacity() + q.offer(7, 1, TimeUnit.SECONDS) + q.drainTo(to, 2) + to
            + q.poll(1, TimeUnit.SECONDS) + q.drainTo(to) + to;
    }

    public static String references() {
        IntFunction<Queue<Object>> array = ArrayBlockingQueue::new;
        Function<List<Integer>, Queue<Integer>> least = PriorityQueue::new;
        Function<List<Integer>, Queue<Integer>> blocking = PriorityBlockingQueue::new;
        Supplier<Queue<Object>> linked = LinkedBlockingDeque::new;
        Queue<Object> q = array.apply(2);
        String out = of(() -> { List.of("a", "b", "c").forEach(q::add); return 1; }) + q;
        Queue<Integer> p = least.apply(List.of(3, 1, 2));
        Queue<Integer> b = blocking.apply(List.of(3, 1, 2));
        Supplier<Integer> next = p::poll;
        Supplier<Integer> after = b::poll;
        List.of(0, 9).forEach(p::offer);
        List.of(0, 9).forEach(b::offer);
        Predicate<Object> held = q::contains;
        return out + next.get() + next.get() + p + after.get() + after.get() + b + held.test("b") + linked.get().offer("z")
            + of(() -> array.apply(0));
    }

    public static String notComparable() {
        return of(() -> new PriorityQueue<Object>().add(new R(1))) + of(() -> new PriorityBlockingQueue<Object>().add(new R(1)));
    }

    public static String throwingOffer() {
        StringBuilder out = new StringBuilder();
        Comparator<Integer> noSevens = (a, b) -> {
            if (a == 7 && b == 1) throw new IllegalStateException("seven");
            return a == 7 ? -1 : a - b;
        };
        for (Queue<Integer> q : List.<Queue<Integer>>of(new PriorityQueue<>(noSevens), new PriorityBlockingQueue<>(9, noSevens))) {
            q.addAll(List.of(1, 2, 3, 4));
            out.append(of(() -> q.add(7))).append(q.size()).append(q).append('|');
        }
        return out.toString();
    }

    public static String countedTake() throws Exception {
        Thread.currentThread().interrupt();
        return of(() -> linked(1).take());
    }

    public static String countedOverride() {
        Doubling q = new Doubling();
        q.add("a");
        return q.toString();
    }

    public static void main(String[] rows) throws Exception {
        for (String row : rows) {
            System.out.println(row + "=" + Probe.class.getMethod(row).invoke(null));
        }
    }
}
