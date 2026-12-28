package demo;
import java.lang.annotation.*;
import java.util.*;
import java.util.function.*;
import java.lang.invoke.*;
public class Probe {
    static List<String> g = new ArrayList<>(List.of("x", "y"));
    static int bad(String s) { g.add(s); throw new IllegalStateException(s); }
    static int note(String s) { g.add(s); return 1; }
    static Object give() { g.clear(); return "g"; }
    static String at(Object o) { return o + "|" + g; }
    // 1: resolution order
    public static String hiddenProtected() { return at(demo.pa.PA.Child.F); }
    public static String inheritedPublic() { return at(demo.pa.PA.PubChild.F); }
    public static String hiddenPackage() { return at(demo.pa.PA.PkChild.F); }
    static class Sub extends demo.pa.PA.SubChild { static Object read() { return F; } }
    public static String protectedFromSub() { return at(Sub.read()); }
    static class PkgParent { static Object F = "pkg"; }
    static class PkgChild extends PkgParent implements lib.L.EmptyC { }
    public static String packageSame() { return at(PkgChild.F); }
    static class ProParent { protected static Object F = "pro"; }
    static class ProChild extends ProParent implements lib.L.EmptyC { }
    public static String protectedSame() { return at(ProChild.F); }
    // 2: only the declaring class
    interface FieldsChild extends lib.L.FieldsO { int BAD = bad("child"); }
    public static String inheritedInterfaceField() { return at(FieldsChild.F); }
    static class ThrowParent { static int B = bad("parent"); }
    static class Q extends ThrowParent implements lib.L.FieldsQ { }
    public static String superThrows() { return at(Q.F); }
    static class PutSub extends lib.L.PutBase { static int N = note("putsub"); }
    public static String putInherited() { PutSub.X = 5; return at(PutSub.X); }
    static class DP { static Object V = "v"; }
    static class DC extends DP { static int N = note("dc"); }
    public static String jarInherited() { return at(DC.V); }
    static class Own extends DP { static Object W = "w"; static int N = note("own"); }
    public static String ownField() { return at(Own.W); }
    // 3: enum defaults
    enum Thrower { A; static { bad("thrower"); } }
    enum Noter { A; static { note("noter"); } }
    enum FaceEnum implements lib.L.OmFace { A }
    @Retention(RetentionPolicy.RUNTIME) @interface DefA { Thrower a() default Thrower.A; lib.L.OmEnum b() default lib.L.OmEnum.A; }
    @DefA static class UsesA { }
    public static String defaultsOmitted() { try { return at(UsesA.class.isAnnotationPresent(Deprecated.class)); } catch (Throwable t) { return at(t.getClass()); } }
    @Retention(RetentionPolicy.RUNTIME) @interface DefB { FaceEnum a() default FaceEnum.A; Noter b() default Noter.A; }
    @DefB static class UsesB { }
    public static String defaultsFace() { return at(UsesB.class.isAnnotationPresent(Deprecated.class)); }
    interface Inert { Object F = note("inert"); }
    enum InertEnum implements Inert { A }
    enum Plain { A }
    @Retention(RetentionPolicy.RUNTIME) @interface DefC { InertEnum a() default InertEnum.A; Noter2 b() default Noter2.A; }
    enum Noter2 { A; static { note("noter2"); } }
    @DefC static class UsesC { }
    public static String defaultsInert() { return at(UsesC.class.isAnnotationPresent(Deprecated.class)); }
    // 4: omitted annotation interface and superclass
    @lib.L.OmAnn static class UsesOm { }
    public static String omittedAnnotation() { return at(UsesOm.class.isAnnotationPresent(Deprecated.class)); }
    static class SubOm extends lib.L.OmSuper { }
    public static String omittedSuper() { return at(SubOm.class.getDeclaredAnnotations().length); }
    public static String omittedSuperGet() { return at(SubOm.class.getAnnotation(Deprecated.class)); }
    @lib.L.OmAnn4 static class UsesOm4 { @lib.L.OmAnn4 public int f; }
    public static String omittedOnField() throws Exception { return at(UsesOm4.class.getField("f").isAnnotationPresent(Deprecated.class)); }
    // 5: initializers that can throw or never settle
    enum LowNull { A(null); final String s; LowNull(String s) { this.s = s.toLowerCase(); } }
    @Retention(RetentionPolicy.RUNTIME) @interface DefD { LowNull a() default LowNull.A; Noter3 b() default Noter3.A; }
    enum Noter3 { A; static { note("noter3"); } }
    @DefD static class UsesD { }
    public static String defaultsLowNull() { try { return at(UsesD.class.isAnnotationPresent(Deprecated.class)); } catch (Throwable t) { return at(t.getClass().getName()); } }
    enum Cycle { A; static int f(int n) { return g(n); } static int g(int n) { return f(n); } static final int V = f(1); }
    @Retention(RetentionPolicy.RUNTIME) @interface DefE { Cycle a() default Cycle.A; Noter4 b() default Noter4.A; }
    enum Noter4 { A; static { note("noter4"); } }
    enum LowName { A, B; final String s = name().toLowerCase(Locale.ROOT); final int o = ordinal(); final String t = "k" + s; final int[] arr = {1, 2}; }
    @Retention(RetentionPolicy.RUNTIME) @interface DefF { LowName a() default LowName.A; Noter5 b() default Noter5.A; }
    enum Noter5 { A; static { note("noter5"); } }
    @DefF static class UsesF { }
    public static String defaultsLowName() { return at(UsesF.class.isAnnotationPresent(Deprecated.class)); }
    enum Bounds { A; static final int[] X = new int[1]; static { X[3] = 1; } }
    @Retention(RetentionPolicy.RUNTIME) @interface DefG { Bounds a() default Bounds.A; Noter6 b() default Noter6.A; }
    enum Noter6 { A; static { note("noter6"); } }
    @DefG static class UsesG { }
    public static String defaultsBounds() { try { return at(UsesG.class.isAnnotationPresent(Deprecated.class)); } catch (Throwable t) { return at(t.getClass().getName()); } }
    enum Body { A { int v() { return 1; } }, B("q", 3L) { int v() { return 2; } }; String s; long l; Body() { this("z", 1L); } Body(String s, long l) { this.s = s; this.l = l; } abstract int v(); }
    @Retention(RetentionPolicy.RUNTIME) @interface DefH { Body a() default Body.A; Noter7 b() default Noter7.A; }
    enum Noter7 { A; static { note("noter7"); } }
    @DefH static class UsesH { }
    public static String defaultsBody() { return at(UsesH.class.isAnnotationPresent(Deprecated.class)); }
    // 6: reflective metafactory
    interface SamDef { Object F = give(); void run(); default int d() { return 1; } }
    interface SamBad { Object F = bad("sam"); void run(); default int d() { return 1; } }
    interface SamPlain { Object F = give(); void run(); }
    interface SamBad2 { Object F = bad("sam2"); void run(); default int d() { return 1; } }
    public static void target() { }
    static CallSite site(Class<?> sam) throws Throwable {
        MethodHandles.Lookup l = MethodHandles.lookup(); MethodType v = MethodType.methodType(void.class);
        return LambdaMetafactory.metafactory(l, "run", MethodType.methodType(sam), v, l.findStatic(Probe.class, "target", v), v);
    }
    public static String metaDefault() throws Throwable { site(SamDef.class); return at("m"); }
    public static String metaPlain() throws Throwable { site(SamPlain.class); return at("m"); }
    static String chain(Throwable t) { StringBuilder b = new StringBuilder(); for (; t != null; t = t.getCause()) b.append(t).append(" < "); return b.toString(); }
    public static String metaBad() { try { site(SamBad.class); return at("m"); } catch (Throwable t) { return at(t.getClass().getName()); } }
    public static String metaBadChain() { try { site(SamBad2.class); return at("m"); } catch (Throwable t) { return at(chain(t)); } }
    // 8: a cause whose message the runtime does not know
    static String none() { return null; }
    static Object nullText() { String s = none(); return s.length(); }
    interface Npe { Object F = nullText(); void run(); default int d() { return 1; } }
    public static String lambdaNpe() { try { Npe n = () -> { }; return at("m"); } catch (Throwable t) { return at(t.getMessage()); } }
    static Object neg() { return new int[-g.size()]; }
    interface Neg { Object F = neg(); void run(); default int d() { return 1; } }
    public static String lambdaNeg() { try { Neg n = () -> { }; return at("m"); } catch (Throwable t) { return at(t.getMessage()); } }
    static Object next() { return Collections.emptyIterator().next(); }
    interface Nse { Object F = next(); void run(); default int d() { return 1; } }
    public static String lambdaNse() { try { Nse n = () -> { }; return at("m"); } catch (Throwable t) { return at(t.getMessage()); } }
    static Object plainThrow() { throw new IllegalStateException(); }
    interface Ise { Object F = plainThrow(); void run(); default int d() { return 1; } }
    public static String lambdaIse() { try { Ise n = () -> { }; return at("m"); } catch (Throwable t) { return at(t.getMessage()); } }
    static Object cast() { Object o = g; return (Integer) o; }
    interface Cce { Object F = cast(); void run(); default int d() { return 1; } }
    public static String lambdaCce() { try { Cce n = () -> { }; return at("m"); } catch (Throwable t) { return at(t.getMessage()); } }
    static Object err() { throw new AssertionError(); }
    interface Err { Object F = err(); void run(); default int d() { return 1; } }
    public static String lambdaPlainError() { try { Err n = () -> { }; return at("m"); } catch (Throwable t) { return at(t.getMessage()); } }
    static int deep(int n) { return deep(n + 1) + 1; }
    interface Deep { Object F = deep(0); void run(); default int d() { return 1; } }
    public static String lambdaDeep() { try { Deep n = () -> { }; return at("m"); } catch (Throwable t) { return at(t.getMessage()); } }
    // Prints `row=answer` for every row (public static String method without arguments); rows must catch what they expect.
    public static void main(String[] a) {
        for (var m : Probe.class.getDeclaredMethods()) {
            if (m.getReturnType() != String.class || m.getParameterCount() != 0 || !java.lang.reflect.Modifier.isPublic(m.getModifiers())) continue;
            if (a.length > 0 && !m.getName().equals(a[0])) continue;
            String r; try { r = (String) m.invoke(null); } catch (Throwable t) { r = "THROWN " + (t.getCause() == null ? t : t.getCause()); }
            System.out.println(m.getName() + "=" + ("" + r).replace("\n", "\\n"));
        }
    }
}
