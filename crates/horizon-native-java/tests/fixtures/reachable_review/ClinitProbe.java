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

    static class PutSub extends lib.Init.PutBase {}
    static class RefSub extends lib.Init.RefBase {}
    static class NewImpl implements lib.Init.Defaulted {}
    static class PingImpl implements lib.Init.Defaulted {
        static void ping() {}
    }
    interface Mid extends lib.Init.Defaulted {}
    static class MidImpl implements Mid {}
    static class FieldImpl implements lib.Init.Fields {}
    static class LaterImpl implements lib.Init.Fields {}
    interface FieldsChild extends lib.Init.Fields {}
    static class HeldSub extends lib.Init.Holder {}
    static class PlainImpl implements lib.Init.Fields {}
    interface Local {
        default int local() { return 1; }
    }
    static class KnownImpl implements Local, Runnable, net.fabricmc.api.ModInitializer {
        public void run() {}
        public void onInitialize() {}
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

    public static String ctorRef() {
        global.add("a");
        java.util.function.Supplier<Object> make = lib.Init.Ref::new;
        make.get();
        return "" + global.size();
    }

    public static String ctorRefFunction() {
        global.add("a");
        java.util.function.Function<Integer, Object> make = lib.Init.RefArg::new;
        make.apply(1);
        return "" + global.size();
    }

    public static String ctorRefStream() {
        global.add("a");
        java.util.stream.Stream.of(1).map(lib.Init.RefMap::new).forEach(made -> {});
        return "" + global.size();
    }

    public static String subCtorRef() {
        global.add("a");
        java.util.function.Supplier<Object> make = RefSub::new;
        make.get();
        return "" + global.size();
    }

    public static String staticRef() {
        global.add("a");
        Runnable call = lib.Init.CallRef::touch;
        call.run();
        return "" + global.size();
    }

    // An interface with a default method is initialized with the class.
    public static String interfaceNew() {
        global.add("a");
        new NewImpl();
        return "" + global.size();
    }

    public static String interfaceStaticCall() {
        global.add("a");
        PingImpl.ping();
        return "" + global.size();
    }

    public static String interfaceThroughInterface() {
        global.add("a");
        new MidImpl();
        return "" + global.size();
    }

    // The field is the omitted interface's: reading it initializes that interface.
    public static String interfaceField() {
        global.add("a");
        Object o = FieldImpl.F;
        return "" + global.size();
    }

    public static String interfaceFieldLater() {
        new LaterImpl();
        fresh = new ArrayList<>();
        fresh.add("b");
        Object o = LaterImpl.F;
        return "" + fresh.size();
    }

    public static String interfaceFieldOfInterface() {
        fresh = new ArrayList<>();
        fresh.add("b");
        Object o = FieldsChild.F;
        return "" + fresh.size();
    }

    public static String superInterfaceField() {
        new HeldSub();
        fresh = new ArrayList<>();
        fresh.add("b");
        Object o = HeldSub.F;
        return "" + fresh.size();
    }

    // No default method, so Java does not initialize it; that is not known here.
    public static String interfaceWithoutDefault() {
        global.add("a");
        new PlainImpl();
        return "" + global.size();
    }

    public static String knownInterfaces() {
        global.add("a");
        new KnownImpl();
        return "" + global.size();
    }

    // The write goes to the omitted superclass's field.
    public static String inheritedPut() {
        PutSub.X = 5;
        return "" + PutSub.X;
    }

    public static String inheritedPutTaints() {
        global.add("a");
        PutSub.X = 5;
        return "" + global.size();
    }

    public static String loaderStatic() {
        global.add("a");
        Object event = net.fabricmc.api.Events.EVENT;
        return "" + global.size();
    }
}
