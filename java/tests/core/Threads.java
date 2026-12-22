// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// MAX_CYCLES: 40000000
/**
 * Green threads (tinyjvm.Rt): start/join, a synchronized counter with
 * interleaving, wait/notify producer-consumer, sleep ordering, interrupt,
 * thread names, and the program waiting for a thread that outlives main.
 */
public class Threads {
    static final Object lock = new Object();
    static int counter;

    static final class Box {
        private int value;
        private boolean full;

        synchronized void put(int v) throws InterruptedException {
            synchronized (this) {
                while (full) wait();
                value = v;
                full = true;
                notifyAll();
            }
        }

        int take() throws InterruptedException {
            synchronized (this) {
                while (!full) wait();
                full = false;
                notifyAll();
                return value;
            }
        }
    }

    public static void main(String[] args) throws Exception {
        System.out.println("main is " + Thread.currentThread().getName());

        // start / join
        final int[] sums = new int[2];
        Thread a = new Thread(new Runnable() {
            public void run() {
                for (int i = 1; i <= 100; i++) sums[0] += i;
            }
        }, "worker");
        Thread b = new Thread() {
            public void run() {
                for (int i = 1; i <= 10; i++) sums[1] += i * i;
            }
        };
        a.start();
        b.start();
        a.join();
        b.join();
        System.out.println(a.getName() + " " + sums[0] + " " + b.getName() + " " + sums[1] + " " + a.isAlive());

        // synchronized counter, interleaved by yield
        Runnable inc = new Runnable() {
            public void run() {
                for (int i = 0; i < 300; i++) {
                    synchronized (lock) {
                        int c = counter;
                        if (i % 50 == 0) Thread.yield();      // another thread runs inside? no: it blocks
                        counter = c + 1;
                    }
                    if (i % 30 == 0) Thread.yield();
                }
            }
        };
        Thread[] incs = {new Thread(inc), new Thread(inc), new Thread(inc)};
        for (Thread t : incs) t.start();
        for (Thread t : incs) t.join();
        System.out.println("counter " + counter);

        // producer / consumer with wait / notify
        final Box box = new Box();
        final int[] got = new int[1];
        Thread consumer = new Thread() {
            public void run() {
                try {
                    for (int i = 0; i < 5; i++) got[0] = got[0] * 10 + box.take();
                } catch (InterruptedException e) {
                    got[0] = -1;
                }
            }
        };
        consumer.start();
        for (int i = 1; i <= 5; i++) box.put(i);
        consumer.join();
        System.out.println("consumed " + got[0]);

        // sleep ordering
        final StringBuilder order = new StringBuilder();
        Thread[] sleepers = new Thread[3];
        int[] ms = {30, 10, 20};
        for (int i = 0; i < 3; i++) {
            final int d = ms[i];
            final String n = "s" + d;
            sleepers[i] = new Thread() {
                public void run() {
                    try {
                        Thread.sleep(d);
                    } catch (InterruptedException e) {
                        return;
                    }
                    synchronized (order) {
                        order.append(n).append(' ');
                    }
                }
            };
            sleepers[i].start();
        }
        for (Thread t : sleepers) t.join();
        System.out.println("order " + order);

        // interrupt a sleeping thread
        final String[] res = new String[1];
        Thread sleepy = new Thread() {
            public void run() {
                try {
                    Thread.sleep(100000);
                    res[0] = "woke";
                } catch (InterruptedException e) {
                    res[0] = "interrupted";
                }
            }
        };
        sleepy.start();
        Thread.sleep(5);
        sleepy.interrupt();
        sleepy.join();
        System.out.println(res[0]);

        // a thread that outlives main
        new Thread() {
            public void run() {
                try {
                    Thread.sleep(10);
                } catch (InterruptedException e) {
                    return;
                }
                System.out.println("late");
            }
        }.start();
        System.out.println("main done");
    }
}
