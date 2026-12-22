// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
import tinyjvm.Out;

/** Step 5 slice 1: every conditional branch, loops, goto. */
public class Branches {
    static void cmp(int a, int b) {
        int r = 0;
        if (a == b) r |= 1;
        if (a != b) r |= 2;
        if (a < b) r |= 4;
        if (a >= b) r |= 8;
        if (a > b) r |= 16;
        if (a <= b) r |= 32;
        Out.println(r);
    }

    static void zero(int a) {
        int r = 0;
        if (a == 0) r |= 1;
        if (a != 0) r |= 2;
        if (a < 0) r |= 4;
        if (a >= 0) r |= 8;
        if (a > 0) r |= 16;
        if (a <= 0) r |= 32;
        Out.println(r);
    }

    public static void main(String[] args) {
        int[] dummy = null;
        cmp(1, 2);
        cmp(2, 1);
        cmp(3, 3);
        cmp(-5, 5);
        cmp(Integer.MIN_VALUE, Integer.MAX_VALUE);
        cmp(Integer.MAX_VALUE, Integer.MIN_VALUE);
        zero(0);
        zero(1);
        zero(-1);
        zero(Integer.MIN_VALUE);

        // references: args is null here (and on the host it is an empty array)
        String s = null;
        Object o = s;
        if (o == null) Out.println(1); else Out.println(0);
        if (o != null) Out.println(1); else Out.println(0);
        if (o == s) Out.println(1); else Out.println(0);
        if (o != s) Out.println(1); else Out.println(0);
        if (dummy == null) Out.println(1);

        // loops
        int sum = 0;
        for (int i = 0; i < 100; i++) sum += i;
        Out.println(sum);
        int n = 27, steps = 0;
        while (n != 1) {
            if ((n & 1) == 0) n = n / 2; else n = 3 * n + 1;
            steps++;
        }
        Out.println(steps);
        int k = 0;
        do { k += 3; } while (k < 50);
        Out.println(k);
        int primes = 0;
        for (int c = 2; c < 200; c++) {
            boolean p = true;
            for (int d = 2; d * d <= c; d++) {
                if (c % d == 0) { p = false; break; }
            }
            if (p) primes++;
        }
        Out.println(primes);
        outer:
        for (int i = 0; i < 10; i++) {
            for (int j = 0; j < 10; j++) {
                if (j == 5) continue outer;
                if (i == 7) break outer;
                sum -= j;
            }
        }
        Out.println(sum);
        boolean t = sum > 0, f = sum < 0;
        Out.println(t && !f ? 11 : 22);
        Out.println(t ^ f ? 33 : 44);
    }
}
