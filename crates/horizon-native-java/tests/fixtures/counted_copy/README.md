# A list built by a copy constructor over an unknown source

Issue #745. `new ArrayList<>(x)` with `x` the result of a counted call (`Collections.synchronizedCollection(..)`,
`checkedCollection(..)`, `IdentityHashMap.keySet()`, ...) is counted, and the list it builds holds contents no model
knows. It used to get no collection state at all, so its first use ended in an internal `Metadata` error.

`demo/Probe.java` is the only class the test ships. Each public static `String` method is one row, `name=<result>`;
`main` prints every row, and `java25.txt` is that raw output, unedited. `tests/fixture_counted_copy.rs` sorts the rows
into three groups:

- answered exactly as Java: a copy that is never read (identity, null check, passing it on), a copy emptied by
  `clear()` (also after appends, through a synchronized view and on a jar subclass), and a jar subclass's own override;
- refused with `UnknownValueUsed` naming the producing call: every member of the list that reads its contents. The set,
  queue and map constructors, `addAll` and `putAll` over an unknown source already refused at the call;
- counted: the unknown list handed to another collection (`new ArrayList<>(copy)`, `addAll(copy)`,
  `new HashSet<>(copy)`).

The lists affected are `ArrayList`, `LinkedList`, `Vector`, `CopyOnWriteArrayList` and jar subclasses of them.
Appending at an end (`add(e)`, `addFirst`, `addLast`, `push`, `offer`) reads nothing and leaves the contents unknown.

```sh
cd crates/horizon-native-java/tests/fixtures/counted_copy
J=/usr/lib/jvm/java-25-openjdk/bin   # openjdk 25.0.5.1
$J/javac --release 21 -d classes demo/Probe.java
$J/java -XX:ActiveProcessorCount=1 -Xmx512m -cp classes demo.Probe > java25.txt
rm -r classes
```
