# fastutil iteration order

Open-hash, tree and `Reference` open-hash fastutil collections do not iterate in
insertion order, which is the order the host keeps. `counted.txt` names the
methods of `demo/Probe.java` that show that order and must be counted; one
marked `exact` reads the order without depending on it, so it must also answer
as `java25.txt` (the count taints nothing). Every other method must answer as `java25.txt` with no count.

`java25.txt` is the raw output of JDK 25 with fastutil 8.5.18 (Apache-2.0):

    javac -d out -cp fastutil-8.5.18.jar demo/Probe.java
    java -cp out:fastutil-8.5.18.jar demo.Probe > java25.txt

`platform/` holds compile-time stand-ins for the default test. The ignored test
compiles the same probe against the real jar (`FASTUTIL_JAR`), whose call
descriptors are the ones a mod has.

A second probe, inside the test file, checks that an order read makes an item bar
inexact and that a collection nested in what Gson or a stream codec writes is
counted.
