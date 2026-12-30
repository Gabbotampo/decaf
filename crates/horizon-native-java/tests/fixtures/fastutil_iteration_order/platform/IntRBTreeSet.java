package it.unimi.dsi.fastutil.ints;

/** A compile-time stand-in for the fastutil class; it is not packed into the jar. */
public class IntRBTreeSet extends java.util.TreeSet<Integer> {
    public int firstInt() {
        return first();
    }

    public int lastInt() {
        return last();
    }
}
