// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package java.lang;

import tinyjvm.Rt;

/**
 * Minimal Class (runtime-library version): name queries, isInstance,
 * getSuperclass and getEnumConstants; no reflection. Instances are
 * created once per class by tinyjvm.Rt.classObject (Foo.class,
 * getClass()). id: the class id, arrays -1 - atype (docs/SPEC.md).
 */
public final class Class<T> {
    private int id;            // slot 0, written by Rt.classObject
    private String name;

    private Class() {}

    /** Binary name: "java.lang.String", "Outer$Inner", "[I". */
    public String getName() {
        if (name == null) name = Rt.classNameOf(id);
        return name;
    }

    /** Name without package and enclosing class; arrays: "int[]", "Object[]". */
    public String getSimpleName() {
        if (isArray()) {
            String n = getCanonicalName();
            return n.substring(n.lastIndexOf('.') + 1);
        }
        String n = getName();
        int i = Math.max(n.lastIndexOf('.'), n.lastIndexOf('$'));
        return n.substring(i + 1);
    }

    /** Name with '.' for nested classes; arrays: "int[]", "java.lang.Object[]". */
    public String getCanonicalName() {
        if (isArray()) {
            int t = -1 - id;
            if (t == 0x1FF) return "java.lang.Object[]";
            String[] p = {"boolean", "char", "float", "double", "byte", "short", "int", "long"};
            return p[t - 4] + "[]";
        }
        return getName().replace('$', '.');
    }

    public String getTypeName() {
        return isArray() ? getCanonicalName() : getName();
    }

    public boolean isArray() {
        return id < 0;
    }

    public boolean isInterface() {
        int[] m = Rt.mem();
        return id >= 0 && (m[Rt.classRec(m, id) + 3] & 0x200) != 0;
    }

    public boolean isPrimitive() {
        return false;
    }

    public boolean isEnum() {
        return getSuperclass() == Enum.class;
    }

    public boolean isInstance(Object o) {
        if (o == null) return false;
        int oid = Rt.classIdOf(o);
        if (id < 0) return oid == id || (id == -1 - 0x1FF && oid < 0);
        int[] m = Rt.mem();
        int th = m[Rt.classRec(m, id) + 13];
        if (th == H_OBJECT) return true;
        for (int c = oid; c >= 0; c = Rt.superId(m, c)) {
            int r = Rt.classRec(m, c);
            if (m[r + 13] == th || Rt.implementsIface(m, r, th)) return true;
        }
        return false;
    }

    private static final int H_OBJECT = 0x67ceb7c8;    // hash of java/lang/Object

    @SuppressWarnings("unchecked")
    public T cast(Object o) {
        if (o != null && !isInstance(o))
            throw new ClassCastException("Cannot cast " + o.getClass().getName() + " to " + getName());
        return (T) o;
    }

    /** The superclass; null for java.lang.Object and interfaces. */
    @SuppressWarnings("unchecked")
    public Class<? super T> getSuperclass() {
        int[] m = Rt.mem();
        int s;
        if (id < 0) {
            s = Rt.findClass(m, H_OBJECT);
        } else {
            int rec = Rt.classRec(m, id);
            if ((m[rec + 3] & 0x200) != 0 || (m[rec + 4] & 0xFFFF) == 0) return null;
            s = Rt.superId(m, id);           // -1: java/lang/Object not loaded
        }
        return s < 0 ? null : (Class<? super T>) Rt.classObject(s);
    }

    /** The constants of an enum class in ordinal order, null for other classes. */
    @SuppressWarnings("unchecked")
    public T[] getEnumConstants() {
        if (!isEnum()) return null;
        return (T[]) Enum.constants(this);
    }

    public boolean desiredAssertionStatus() {
        return false;
    }

    public String toString() {
        return (isInterface() ? "interface " : "class ") + getName();
    }
}
