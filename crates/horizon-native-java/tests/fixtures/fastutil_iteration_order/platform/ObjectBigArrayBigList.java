package it.unimi.dsi.fastutil.objects;

/** A compile-time stand-in for the fastutil class; it is not packed into the jar. */
public class ObjectBigArrayBigList<K> extends java.util.AbstractCollection<K> {
    public boolean add(K value) { return true; }
    public java.util.Iterator<K> iterator() { return null; }
    public int size() { return 0; }
}
