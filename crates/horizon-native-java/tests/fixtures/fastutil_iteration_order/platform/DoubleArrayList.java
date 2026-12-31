package it.unimi.dsi.fastutil.doubles;

/** A compile-time stand-in for the fastutil class; it is not packed into the jar. */
public class DoubleArrayList extends java.util.ArrayList<Double> {
    public boolean add(double value) { return true; }
}
