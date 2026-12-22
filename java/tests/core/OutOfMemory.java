// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// HOST_OPTS: -Xmx16m
/**
 * OutOfMemoryError: filling the heap with reachable arrays throws it (the
 * allocation is the first instruction of the try block, so the handler must
 * match the allocating instruction); after dropping them allocation works.
 */
public class OutOfMemory {
    static Object[] chain;

    public static void main(String[] args) {
        int n = 0;
        try {
            for (;;) {
                Object[] node = new Object[2];
                node[0] = chain;
                node[1] = new int[4000];
                chain = node;
                n++;
            }
        } catch (OutOfMemoryError e) {
            chain = null;
            System.out.println("caught " + e);
        }
        int[] big = null;
        try {
            big = new int[1000];
        } catch (OutOfMemoryError e) {
            System.out.println("still out of memory");
        }
        System.out.println("recovered " + (big != null) + " " + (n > 10));
    }
}
