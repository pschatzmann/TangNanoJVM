// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// MAX_CYCLES: 60000000
/**
 * StackOverflowError: unbounded recursion is caught, twice (the reserve is
 * closed again after the first), and in a second thread.
 */
public class StackOverflow {
    static int depth;

    static int down(int n) {
        depth++;
        return down(n + 1) + 1;
    }

    static boolean overflow() {
        depth = 0;
        try {
            down(0);
        } catch (StackOverflowError e) {
            return depth > 20;
        }
        return false;
    }

    public static void main(String[] args) throws InterruptedException {
        System.out.println("first " + overflow());
        System.out.println("second " + overflow());
        Thread t = new Thread(new Runnable() {
            public void run() {
                System.out.println("thread " + overflow());
            }
        });
        t.start();
        t.join();
        try {
            down(0);
        } catch (Error e) {
            System.out.println("caught " + e);
        }
    }
}
