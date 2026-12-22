// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann

/**
 * Allocates several times the simulated heap (256 KB in tb_core) while
 * keeping some structures alive: the garbage collector must free the
 * garbage (unreachable arrays, strings, cycles) and keep everything that
 * is still referenced from locals, statics and other objects intact.
 */
public class GcStress {
    static final class Node {
        final int value;
        Node next;
        int[] payload;

        Node(int value, Node next) {
            this.value = value;
            this.next = next;
            payload = new int[8];
            for (int i = 0; i < payload.length; i++) payload[i] = value * 10 + i;
        }
    }

    static final class Pair {
        Pair other;
        final byte[] data = new byte[64];
    }

    static Node kept;                        // reachable from a static
    static final String NAME = "constant";   // String constant (cp root)

    public static void main(String[] args) {
        for (int i = 0; i < 50; i++) kept = new Node(i, kept);
        Object[] table = new Object[32];     // reachable from a local
        int garbage = 0;
        for (int round = 0; round < 3000; round++) {
            int[] tmp = new int[100];        // garbage after this iteration
            tmp[99] = round;
            garbage += tmp[99] & 1;
            if (round % 10 == 0) {
                Pair a = new Pair();         // a cycle that becomes garbage
                Pair b = new Pair();
                a.other = b;
                b.other = a;
            }
            if (round % 100 == 0) {
                table[(round / 100) % 32] = "r" + round;   // replaces an older string
            }
            if (round == 1500) System.gc();
        }
        int sum = 0;
        int n = 0;
        for (Node p = kept; p != null; p = p.next) {
            sum += p.value;
            for (int i = 0; i < p.payload.length; i++) {
                if (p.payload[i] != p.value * 10 + i) System.out.println("payload broken at " + p.value);
            }
            n++;
        }
        System.out.println("nodes " + n + " sum " + sum + " odd " + garbage);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 32; i += 8) sb.append(table[i]).append(' ');
        System.out.println(sb + NAME);
    }
}
