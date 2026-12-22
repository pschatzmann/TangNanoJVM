// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
/**
 * synchronized methods (instance and static): two threads update shared
 * counters with a thread switch inside the critical section (read, yield,
 * write), so without locking updates would be lost. An exception leaving a
 * synchronized method must release the lock.
 */
public class SyncMethods {
    int count;
    static int total;

    synchronized void add(int k) {
        int c = count;
        Thread.yield();                       // the other thread must wait here
        count = c + k;
    }

    static synchronized void addTotal(int k) {
        int t = total;
        Thread.yield();
        total = t + k;
    }

    synchronized int failIf(boolean fail) {
        if (fail) throw new IllegalStateException("fail");
        return count;
    }

    synchronized long wide(int k) {           // long return through the exit path
        switch (k) {
            case 1: return 10L;
            case 2: return -20L;
            default: return k;
        }
    }

    public static void main(String[] args) throws InterruptedException {
        final SyncMethods s = new SyncMethods();
        Thread t = new Thread(new Runnable() {
            public void run() {
                for (int i = 0; i < 50; i++) {
                    s.add(1);
                    addTotal(2);
                }
            }
        });
        t.start();
        for (int i = 0; i < 50; i++) {
            s.add(3);
            addTotal(5);
        }
        t.join();
        System.out.println("count " + s.count + " total " + total);
        try {
            s.failIf(true);
        } catch (IllegalStateException e) {
            System.out.println("caught " + e.getMessage());
        }
        // the lock must be free again: another thread can enter
        Thread u = new Thread(new Runnable() {
            public void run() {
                System.out.println("other thread sees " + s.failIf(false));
            }
        });
        u.start();
        u.join();
        System.out.println(s.wide(1) + " " + s.wide(2) + " " + s.wide(7));
    }
}
