package demo;

import java.util.ArrayList;
import java.util.List;

// #716: static initializers of omitted `lib.Init` classes. Each row runs in its
// own JVM (and on its own host), so every row is the first trigger it makes.
public class Probe {
    public static final List<String> global = new ArrayList<>();
    public static List<String> fresh;
    static int seen;

    static class Sub extends lib.Init.Base {
        static void poke() {}
    }

    public static String getStatic() {
        global.add("a");
        int x = lib.Init.Get.X;
        return "" + global.size();
    }

    public static String putStatic() {
        global.add("a");
        lib.Init.Put.Y = 5;
        return "" + global.size();
    }

    public static String putThenGet() {
        lib.Init.Read.Y = 5;
        return "" + lib.Init.Read.Y;
    }

    // `new` initializes before the constructor's argument is evaluated.
    public static String newObject() {
        global.add("a");
        new lib.Init.Make(seen = global.size());
        return "" + seen;
    }

    public static String superClass() {
        global.add("a");
        Sub.poke();
        return "" + global.size();
    }

    public static String invokeStatic() {
        global.add("a");
        lib.Init.Call.touch();
        return "" + global.size();
    }

    // The second access does not initialize again: `fresh` stays exact.
    public static String secondGet() {
        int x = lib.Init.Once.X;
        fresh = new ArrayList<>();
        fresh.add("b");
        int y = lib.Init.Once.X;
        return "" + fresh.size();
    }

    // `P` is Parent's field: reading it through Child initializes Parent only,
    // so the later read of Child's own field still runs Child's initializer.
    public static String inheritedThenOwn() {
        int p = lib.Init.Child.P;
        fresh = new ArrayList<>();
        fresh.add("b");
        int c = lib.Init.Child.C;
        return "" + fresh.size();
    }

    public static String secondPut() {
        lib.Init.Twice.Y = 1;
        fresh = new ArrayList<>();
        fresh.add("b");
        lib.Init.Twice.Y = 2;
        return "" + fresh.size();
    }

    // javac inlines the constant: no access, no initialization.
    public static String constant() {
        global.add("a");
        int k = lib.Init.Constant.K;
        return "" + global.size();
    }

    public static String jdkStatic() {
        global.add("a");
        Object root = java.util.Locale.ROOT;
        return "" + global.size();
    }

    public static String libraryStatic() {
        global.add("a");
        Object empty = org.apache.commons.lang3.ArrayUtils.EMPTY_STRING_ARRAY;
        return "" + global.size();
    }
}
