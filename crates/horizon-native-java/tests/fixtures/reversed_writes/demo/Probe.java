package demo;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;

/** Writes through {@code List.reversed()}, and the reads of a reversed LinkedList. */
public final class Probe {
    record Pos(int x, int y) {}

    interface Body {
        Object run(List<String> list, List<String> view);
    }

    private static List<String> letters() {
        return new ArrayList<>(List.of("b", "a", "c", "a"));
    }

    private static List<String> linked() {
        return new LinkedList<>(List.of("b", "a", "c", "a"));
    }

    private static String on(List<String> list, Body body) {
        List<String> view = list.reversed();
        String answer;
        try {
            answer = String.valueOf(body.run(list, view));
        } catch (RuntimeException e) {
            answer = "!" + e.getClass().getSimpleName();
        }
        return answer + " " + list + " " + view;
    }

    /** The body over an ArrayList, a LinkedList, a subList of each, and a synchronizedList. */
    private static String each(Body body) {
        return on(letters(), body)
                + "; " + on(linked(), body)
                + "; " + on(new ArrayList<>(List.of("b", "a", "c", "a", "z")).subList(0, 4), body)
                + "; " + on(new LinkedList<>(List.of("b", "a", "c", "a", "z")).subList(0, 4), body)
                + "; " + on(Collections.synchronizedList(letters()), body);
    }

    private static List<String> parent(Body body) {
        List<String> whole = new ArrayList<>(List.of("b", "a", "c", "a", "z"));
        on(whole.subList(0, 4), body);
        return whole;
    }

    public static String removeIf() {
        return each((o, r) -> r.removeIf("a"::equals));
    }

    public static String removeIfNone() {
        return each((o, r) -> r.removeIf("z"::equals));
    }

    public static String removeIfOrder() {
        return each((o, r) -> {
            StringBuilder seen = new StringBuilder();
            r.removeIf(x -> {
                seen.append(x);
                return false;
            });
            r.subList(0, 3).removeIf(x -> {
                seen.append(x);
                return false;
            });
            return seen;
        });
    }

    public static String removeIfThrows() {
        return each((o, r) -> {
            int[] calls = {0};
            return r.removeIf(x -> {
                if (calls[0]++ == 2) {
                    throw new IllegalStateException();
                }
                return true;
            });
        });
    }

    public static String reverse() {
        return each((o, r) -> {
            Collections.reverse(r);
            return "";
        });
    }

    public static String subSet() {
        return each((o, r) -> r.subList(1, 3).set(0, "W"));
    }

    public static String subAdd() {
        return each((o, r) -> r.subList(1, 3).add("W"));
    }

    public static String subClear() {
        return each((o, r) -> {
            r.subList(0, 2).clear();
            return "";
        });
    }

    public static String subSub() {
        return each((o, r) -> {
            r.subList(0, 3).subList(1, 2).add("Z");
            return "";
        });
    }

    public static String subListOfSubList() {
        return "" + parent((o, r) -> r.subList(0, 2).add("W"));
    }

    public static String add() {
        return each((o, r) -> r.add("n")) + " " + parent((o, r) -> r.add("n"));
    }

    public static String ends() {
        Body body = (o, r) -> {
            r.addFirst("f");
            r.addLast("l");
            return r.removeFirst() + r.removeLast() + r.removeFirst();
        };
        return each(body) + " " + parent(body);
    }

    public static String clear() {
        Body body = (o, r) -> {
            r.clear();
            return r.size();
        };
        return each(body) + " " + parent(body);
    }

    public static String sort() {
        Body body = (o, r) -> {
            r.sort((x, y) -> x.compareTo(y));
            return "";
        };
        return on(letters(), body) + "; " + on(linked(), body);
    }

    public static String sortSubListView() {
        return "" + parent((o, r) -> {
            r.subList(0, 3).sort(null);
            return "";
        });
    }

    public static String collectionSort() {
        Body body = (o, r) -> {
            Collections.sort(r);
            return "";
        };
        return on(letters(), body) + "; " + on(linked(), body);
    }

    public static String asCollection() {
        return each((o, r) -> {
            Collection<String> c = r;
            c.add("n");
            c.removeIf("b"::equals);
            return c.size();
        });
    }

    private static String records(List<Pos> list) {
        List<Pos> view = list.reversed();
        Pos p = new Pos(1, 2);
        String reads = view.contains(p) + " " + view.indexOf(p) + " " + view.lastIndexOf(p) + " "
                + view.containsAll(List.of(p)) + " "
                + view.equals(List.of(new Pos(1, 2), new Pos(0, 0), new Pos(1, 2))) + " "
                + view.subList(0, 2).contains(p);
        boolean removed = view.remove(p);
        boolean batch = view.removeAll(List.of(new Pos(0, 0)));
        return reads + " " + removed + " " + batch + " " + list.size() + " " + view.size();
    }

    public static String linkedRecords() {
        return records(new LinkedList<>(List.of(new Pos(1, 2), new Pos(0, 0), new Pos(1, 2))));
    }

    public static String arrayRecords() {
        return records(new ArrayList<>(List.of(new Pos(1, 2), new Pos(0, 0), new Pos(1, 2))));
    }

    public static String retainRecords() {
        List<Pos> list = new ArrayList<>(List.of(new Pos(0, 0), new Pos(1, 2)));
        boolean changed = list.reversed().retainAll(List.of(new Pos(1, 2)));
        return changed + " " + list.size() + " " + list.get(0).x();
    }

    public static String linkedEquals() {
        return "" + linked().reversed().equals(List.of("a", "c", "a", "b"))
                + linked().reversed().contains("c") + linked().reversed().indexOf("a");
    }

    private static String refused(List<String> list) {
        StringBuilder out = new StringBuilder();
        List<String> view = list.reversed();
        Runnable[] writes = {
            () -> view.removeIf("a"::equals),
            () -> view.removeIf("q"::equals),
            () -> Collections.reverse(view),
            () -> view.add("n"),
            () -> view.removeFirst(),
            () -> view.sort(null),
            () -> view.replaceAll(x -> x),
            () -> view.subList(0, 1).clear(),
            () -> view.subList(0, 2).set(0, "s"),
            () -> view.remove("q"),
        };
        for (Runnable write : writes) {
            try {
                write.run();
                out.append('.');
            } catch (RuntimeException e) {
                out.append(e.getClass().getSimpleName().charAt(0));
            }
        }
        return out + " " + list;
    }

    public static String immutableView() {
        return refused(List.of("b", "a", "c"));
    }

    public static String emptyImmutableView() {
        return refused(List.of());
    }

    private static String comodification(Body body) {
        return each((o, r) -> {
            Iterator<String> i = o.iterator();
            i.next();
            body.run(o, r);
            return i.next();
        });
    }

    private static String viewComodification(Body body) {
        return each((o, r) -> {
            Iterator<String> i = r.iterator();
            i.next();
            body.run(o, r);
            return i.next();
        });
    }

    public static String cmeListAdd() {
        return comodification((o, r) -> r.add("n"));
    }

    public static String cmeListRemoveIf() {
        return comodification((o, r) -> r.removeIf("a"::equals));
    }

    public static String cmeViewAdd() {
        return viewComodification((o, r) -> o.add("n"));
    }

    public static String cmeViewOwnAdd() {
        return viewComodification((o, r) -> r.add("n"));
    }

    public static String cmeViewSet() {
        return viewComodification((o, r) -> o.set(2, "s"));
    }

    public static String cmeViewSubList() {
        return each((o, r) -> {
            List<String> s = r.subList(0, 2);
            o.add("n");
            return s.size();
        });
    }

    public static String cmeSort() {
        return comodification((o, r) -> {
            Collections.sort(r);
            return null;
        });
    }

    public static String forEachAdding() {
        StringBuilder out = new StringBuilder();
        for (int at = 0; at < 4; at++) {
            List<String> list = letters();
            int[] calls = {0};
            int when = at;
            try {
                list.reversed().forEach(x -> {
                    if (calls[0]++ == when) {
                        list.add("z");
                    }
                });
                out.append(calls[0]);
            } catch (RuntimeException e) {
                out.append('!').append(calls[0]);
            }
        }
        return out.toString();
    }

    /** A control: the list's own members, and a view read without writes. */
    public static String controls() {
        List<String> list = letters();
        List<String> view = list.reversed();
        list.add("d");
        list.removeIf("b"::equals);
        return view + " " + view.get(0) + view.indexOf("a") + view.contains("c") + " " + list;
    }

    public static void main(String[] args) throws Exception {
        for (var m : Probe.class.getDeclaredMethods()) {
            if (java.lang.reflect.Modifier.isPublic(m.getModifiers()) && m.getParameterCount() == 0) {
                System.out.println(m.getName() + "=" + m.invoke(null));
            }
        }
    }
}
