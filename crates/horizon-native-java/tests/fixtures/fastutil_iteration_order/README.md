# fastutil iteration order

Open-hash, tree and `Reference` open-hash fastutil collections do not iterate in
insertion order, which is the order the host keeps. `counted.txt` names the
methods of `demo/Probe.java` that show that order and must be counted; one
marked `exact` reads the order without depending on it, so it must also answer
as `java25.txt` (the count taints nothing). Every other method must answer as `java25.txt` with no count.

`java25.txt` is the raw output of JDK 25 with fastutil 8.5.18 (Apache-2.0):

    javac -d out -cp fastutil-8.5.18.jar demo/Probe.java
    java -cp out:fastutil-8.5.18.jar demo.Probe > java25.txt

The `late...` rows take a stream and then change the set: Java reads the set at
the terminal. The `...Walk` rows walk a set in a way whose answer no order
changes, with elements whose `equals` and `hashCode` record their calls; they
are only counted. `unchangedStream`, `emptyTreeStream`, `unequalSizes`,
`linkedWalk` and `pureWalks` are their exact neighbours.

A stream's `iterator()` of an unchanged set answers as Java does, also in a
later call (a row `a>b` calls `a`, then `b` on the same host); one whose set
changes afterwards is counted. A walker whose code is the JDK's
(`jdkComparatorWalk`, `plainSubclassWalk`) shows no order; the `loud...Walk`
rows, whose comparator, `contains` or `compareTo` is the jar's, are counted.

`demo/Picks.java` holds the calls whose answer is one element that the order
picks (`first`, `firstKey`, `pollFirstEntry`, `findFirst`, ...). Such a call is
answered as any other counted call, so it must not answer as `picks.txt`; a
method named `same...` picks nothing and must. `picks.txt` is JDK 25's output,
sorted:

    java -cp out:fastutil-8.5.18.jar demo.Picks | sort > picks.txt

Two rows are not deterministic in Java: `referenceMap` (identity hashes order
it, run by run) and `parallelFindAny` (any element may be found). Their
recorded values are one run's; the tests only require that they are counted.

`platform/` holds compile-time stand-ins for the default test. The ignored test
compiles the same probe against the real jar (`FASTUTIL_JAR`), whose call
descriptors are the ones a mod has.

A third probe, inside the test file, checks that a walk makes the item bar
computed by it inexact, as is every later result of the same host (the value it
read may be kept anywhere in the jar's state), and that a collection nested in
what Gson or a stream codec writes is counted.
