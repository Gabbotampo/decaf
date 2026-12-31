package it.unimi.dsi.fastutil.ints;

/** A compile-time stand-in for the fastutil class; it is not packed into the jar. */
public class IntArrayList extends java.util.ArrayList<Integer> {
    public boolean add(int value) { return true; }
}
