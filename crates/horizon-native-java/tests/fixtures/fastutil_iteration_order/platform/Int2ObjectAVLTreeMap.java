package it.unimi.dsi.fastutil.ints;

/** A compile-time stand-in for the fastutil class; it is not packed into the jar. */
public class Int2ObjectAVLTreeMap<V> extends java.util.TreeMap<Integer, V> {
    public int firstIntKey() {
        return firstKey();
    }

    public int lastIntKey() {
        return lastKey();
    }
}
