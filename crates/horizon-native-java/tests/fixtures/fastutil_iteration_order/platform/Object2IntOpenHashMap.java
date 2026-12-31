package it.unimi.dsi.fastutil.objects;

/** A compile-time stand-in for the fastutil class; it is not packed into the jar. */
public class Object2IntOpenHashMap<K> extends java.util.HashMap<K, Integer> {
    public int put(K key, int value) { return 0; }
    public int getInt(Object key) { return 0; }
    public int addTo(K key, int amount) { return 0; }
    public int removeInt(Object key) { return 0; }
}
