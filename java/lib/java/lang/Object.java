// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package java.lang;

import tinyjvm.Rt;

/**
 * Root class (runtime-library version). The constructor is a hardware
 * native (no-op); getClass returns the minimal java.lang.Class. wait/notify use the
 * monitors of tinyjvm.Rt (green threads).
 */
public class Object {
    public Object() {}

    public final Class<?> getClass() {
        return (Class<?>) Rt.classObject(Rt.classIdOf(this));
    }

    public boolean equals(Object o) {
        return this == o;
    }

    /** Identity hash: the address (the GC does not move objects). */
    public int hashCode() {
        return Rt.addr(this) >>> 3;
    }

    /** Shallow copy; arrays are always cloneable, objects must implement Cloneable. */
    protected Object clone() throws CloneNotSupportedException {
        if (!Rt.isArray(this) && !(this instanceof Cloneable)) throw new CloneNotSupportedException();
        return Rt.clone(this);
    }

    public String toString() {
        return Rt.className(this) + "@" + Integer.toHexString(hashCode());
    }

    public final void wait() throws InterruptedException {
        Rt.waitOn(this, 0);
    }

    public final void wait(long timeoutMillis) throws InterruptedException {
        if (timeoutMillis < 0) throw new IllegalArgumentException("timeout value is negative");
        Rt.waitOn(this, timeoutMillis == 0 ? 0 : (int) timeoutMillis);
    }

    public final void notify() {
        Rt.notifyOn(this, false);
    }

    public final void notifyAll() {
        Rt.notifyOn(this, true);
    }
}
