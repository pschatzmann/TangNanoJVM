// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
/**
 * Thread stacks: deep recursion in main (more than the old 2K-word main
 * stack), a thread with a 16 KB stack (stackSize constructor), twelve
 * threads with small stacks alive at the same time (more than fit with the
 * default size), and a StackOverflowError caught inside a thread.
 */
public class ThreadStack {
    static int down(int n) {
        return n == 0 ? 0 : 1 + down(n - 1);
    }

    static int overflow(int n) {
        return overflow(n + 1) + 1;
    }

    static final int[] results = new int[12];

    public static void main(String[] args) throws InterruptedException {
        System.out.println("main depth " + down(800));

        final int[] big = new int[1];
        Thread t = new Thread(null, new Runnable() {
            public void run() {
                big[0] = down(400);
            }
        }, "big", 16 * 1024);
        t.start();
        t.join();
        System.out.println("big thread depth " + big[0]);

        Thread[] small = new Thread[12];
        for (int i = 0; i < small.length; i++) {
            final int k = i;
            small[i] = new Thread(null, new Runnable() {
                public void run() {
                    try {
                        Thread.sleep(20);                 // all twelve are alive now
                    } catch (InterruptedException e) {
                        return;
                    }
                    results[k] = down(10 + k);
                }
            }, "small" + i, 2048);
            small[i].start();
        }
        int sum = 0;
        for (int i = 0; i < small.length; i++) {
            small[i].join();
            sum += results[i];
        }
        System.out.println("small threads sum " + sum);

        final boolean[] caught = new boolean[1];
        Thread o = new Thread(new Runnable() {
            public void run() {
                try {
                    overflow(0);
                } catch (StackOverflowError e) {
                    caught[0] = true;
                }
            }
        });
        o.start();
        o.join();
        System.out.println("overflow in thread caught " + caught[0]);
    }
}
