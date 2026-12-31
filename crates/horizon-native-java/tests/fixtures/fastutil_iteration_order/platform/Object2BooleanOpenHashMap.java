package it.unimi.dsi.fastutil.objects;

/** A compile-time stand-in for the fastutil class; it is not packed into the jar. */
public class Object2BooleanOpenHashMap<K> extends java.util.HashMap<K, Boolean> {
    public boolean put(K key, boolean value) { return false; }
    public boolean getBoolean(Object key) { return false; }
}
