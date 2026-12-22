// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package java.lang;

/**
 * Base class of enums (runtime-library version). Every constant registers
 * itself in a list on construction, which valueOf and
 * Class.getEnumConstants search (there is no reflection).
 */
public abstract class Enum<E extends Enum<E>> implements Comparable<E> {
    private final String name;
    private final int ordinal;
    private Enum<?> next;                  // registry, newest first
    private static Enum<?> all;

    protected Enum(String name, int ordinal) {
        this.name = name;
        this.ordinal = ordinal;
        next = all;
        all = this;
    }

    public final String name() {
        return name;
    }

    public final int ordinal() {
        return ordinal;
    }

    public String toString() {
        return name;
    }

    public final boolean equals(Object o) {
        return this == o;
    }

    public final int hashCode() {
        return super.hashCode();
    }

    public final int compareTo(E o) {
        Enum<?> other = o;
        if (getDeclaringClass() != other.getDeclaringClass()) throw new ClassCastException();
        return ordinal - other.ordinal;
    }

    /** The enum class (also for constants with a body, which are subclasses). */
    @SuppressWarnings("unchecked")
    public final Class<E> getDeclaringClass() {
        Class<?> c = getClass();
        Class<?> s = c.getSuperclass();
        return (Class<E>) (s == Enum.class ? c : s);
    }

    public static <T extends Enum<T>> T valueOf(Class<T> type, String name) {
        if (name == null) throw new NullPointerException("Name is null");
        for (Enum<?> e = all; e != null; e = e.next) {
            if (e.getDeclaringClass() == type && e.name.equals(name)) return type.cast(e);
        }
        throw new IllegalArgumentException("No enum constant " + type.getCanonicalName() + "." + name);
    }

    // the constants of enum class type in ordinal order
    static Object[] constants(Class<?> type) {
        int n = 0;
        for (Enum<?> e = all; e != null; e = e.next) {
            if (e.getDeclaringClass() == type) n++;
        }
        Object[] r = new Object[n];
        for (Enum<?> e = all; e != null; e = e.next) {
            if (e.getDeclaringClass() == type && e.ordinal < n) r[e.ordinal] = e;
        }
        return r;
    }
}
