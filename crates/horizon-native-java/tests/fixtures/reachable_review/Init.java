package lib;

// Omitted from the fixture jar (#716): every initializer clears a collection
// the program holds in a static.
public class Init {
    static void clear() { demo.Probe.global.clear(); }

    public static class Get { public static int X; static { clear(); } }
    public static class Put { public static int Y; static { clear(); } }
    public static class Read { public static int Y; static { clear(); } }
    public static class Make { static { clear(); } public Make(int size) {} }
    public static class Base { static { clear(); } }
    public static class Call { static { clear(); } public static void touch() {} }
    public static class Once { public static int X; static { clear(); } }
    public static class Twice { public static int Y; static { clear(); } }
    public static class Parent { public static int P; static { clear(); } }
    public static class Child extends Parent { public static int C; static { demo.Probe.fresh.clear(); } }
    public static class Constant { public static final int K = 3; static { clear(); } }

    public static class PutBase { public static int X; static { clear(); } }

    // Constructor and method references initialize when the reference is invoked.
    public static class Ref { static { clear(); } }
    public static class RefArg { static { clear(); } public RefArg(int size) {} }
    public static class RefMap { static { clear(); } public RefMap(Integer size) {} }
    public static class RefBase { static { clear(); } }
    public static class CallRef { static { clear(); } public static void touch() {} }

    // Interface initializers: these also clear `fresh`, once the program made one.
    static Object cleared() {
        clear();
        if (demo.Probe.fresh != null) demo.Probe.fresh.clear();
        return "";
    }
    public interface Defaulted { Object F = cleared(); default int d() { return 1; } }
    public interface Fields { Object F = cleared(); }
    public interface Held { Object F = cleared(); }
    public static class Holder implements Held {}
}
