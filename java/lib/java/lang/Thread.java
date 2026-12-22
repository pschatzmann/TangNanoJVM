// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package java.lang;

import tinyjvm.Rt;

/**
 * Runtime-library version: green threads scheduled by tinyjvm.Rt (time
 * slices from the timer tick, each thread in its own region of the core's
 * stack). Priorities are recorded but not used.
 */
public class Thread implements Runnable {
    public static final int MIN_PRIORITY = 1;
    public static final int NORM_PRIORITY = 5;
    public static final int MAX_PRIORITY = 10;

    private static int created, unnamed;

    private final Runnable target;
    private String name;
    private boolean daemon;
    private int priority = NORM_PRIORITY;
    private final long id;
    private final long stackSize;      // bytes, 0 = the default (Rt.DEF_STACK words)
    private final ThreadGroup group;

    public Thread() {
        this(null, null, null, 0);
    }

    public Thread(Runnable target) {
        this(null, target, null, 0);
    }

    public Thread(String name) {
        this(null, null, name, 0);
    }

    public Thread(Runnable target, String name) {
        this(null, target, name, 0);
    }

    public Thread(ThreadGroup group, Runnable target) {
        this(group, target, null, 0);
    }

    public Thread(ThreadGroup group, String name) {
        this(group, null, name, 0);
    }

    public Thread(ThreadGroup group, Runnable target, String name) {
        this(group, target, name, 0);
    }

    /**
     * stackSize in bytes (4 per stack slot), rounded up to 1 KB, at least
     * 2 KB; 0 = the default of 4 KB. Fails in start() with an
     * OutOfMemoryError when the thread stack area has no gap that large.
     */
    public Thread(ThreadGroup group, Runnable target, String name, long stackSize) {
        this.group = group;
        this.target = target;
        this.id = ++created;
        this.name = name != null ? name : "Thread-" + unnamed++;
        this.stackSize = stackSize;
    }

    public final ThreadGroup getThreadGroup() {
        return group;
    }

    public void run() {
        if (target != null) target.run();
    }

    public void start() {
        if (Rt.isAlive(this)) throw new IllegalStateException();
        Rt.startThread(this, stackSize);
    }

    public static Thread currentThread() {
        return Rt.currentThread();
    }

    public static void sleep(long millis) throws InterruptedException {
        if (millis < 0) throw new IllegalArgumentException("timeout value is negative");
        Rt.sleep((int) millis);
    }

    public static void yield() {
        Rt.yieldThread();
    }

    public static void onSpinWait() {
        Rt.yieldThread();
    }

    public final void join() throws InterruptedException {
        Rt.join(this, 0);
    }

    public final void join(long millis) throws InterruptedException {
        if (millis < 0) throw new IllegalArgumentException("timeout value is negative");
        Rt.join(this, millis == 0 ? 0 : (int) millis);
    }

    public final boolean isAlive() {
        return Rt.isAlive(this);
    }

    public void interrupt() {
        Rt.interrupt(this);
    }

    public static boolean interrupted() {
        return Rt.interrupted(true);
    }

    public boolean isInterrupted() {
        return this == currentThread() && Rt.interrupted(false);
    }

    public final String getName() {
        return name;
    }

    public final void setName(String name) {
        this.name = name;
    }

    public final boolean isDaemon() {
        return daemon;
    }

    public final void setDaemon(boolean on) {
        daemon = on;
    }

    public final int getPriority() {
        return priority;
    }

    public final void setPriority(int p) {
        if (p < MIN_PRIORITY || p > MAX_PRIORITY) throw new IllegalArgumentException();
        priority = p;
    }

    public long getId() {
        return id;
    }

    public long threadId() {
        return id;
    }

    public String toString() {
        return "Thread[#" + id + "," + name + "," + priority + ",main]";
    }
}
