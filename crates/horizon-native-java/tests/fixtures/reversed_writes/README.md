# Writes through `List.reversed()` (#763)

`demo/Probe.java` runs unchanged on both sides. `java25.txt` is its `main` on
JDK 25, sorted by line:

```sh
javac -d out demo/Probe.java
java -cp out demo.Probe | LC_ALL=C sort > java25.txt
```

Every row must answer as Java does with nothing counted. Most rows run their
body over an `ArrayList`, a `LinkedList`, a `subList` of each and a
`synchronizedList`, and print the answer, the list and the view.

- Writes: `removeIf` (order of the predicate, a throwing predicate),
  `Collections.reverse`, `add`/`addFirst`/`addLast`/`removeFirst`/`removeLast`/
  `clear`, `sort`, `Collections.sort`, the view as a `Collection`, and writes
  through a `subList` of the view.
- A view of an immutable list, empty or not.
- A reversed `LinkedList` with records: `equals`, `contains`, `containsAll`,
  `indexOf`, `lastIndexOf`, `remove`, `removeAll`; `retainAll` on an
  `ArrayList`.
- `ConcurrentModificationException`: iterators of the list and of the view,
  a `subList` of the view, and `forEach`, which checks before each element
  only.
- A `subList` of a view: `forEach`, `removeIf` order, indexed and bulk writes.
- Index failures of a view, `removeIf` of a list its predicate shortens,
  `LinkedList.forEach` removing the last element, and writes that change
  nothing in a view of an unchangeable list.
- `remove(Object)`, `removeAll` and `retainAll` of `Collections.singletonList`,
  which compare by `equals` before they throw.
- A `removeIf` predicate that makes an `ArrayList` outgrow its array, and one
  that writes to its own `subList` of a `subList`.
- `controls`: the list's own writes seen through the view.
