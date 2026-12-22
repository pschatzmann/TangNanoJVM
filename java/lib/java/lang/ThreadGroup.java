// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package java.lang;

/**
 * Minimal ThreadGroup: only a name and a parent, so that the four-argument
 * Thread constructor (with a stack size) can be used. Groups do not
 * control their threads.
 */
public class ThreadGroup {
    private final String name;
    private final ThreadGroup parent;

    public ThreadGroup(String name) {
        this(null, name);
    }

    public ThreadGroup(ThreadGroup parent, String name) {
        this.parent = parent;
        this.name = name;
    }

    public final String getName() {
        return name;
    }

    public final ThreadGroup getParent() {
        return parent;
    }

    public String toString() {
        return "java.lang.ThreadGroup[name=" + name + "]";
    }
}
