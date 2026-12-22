// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
import tinyjvm.Out;

/** Step 5 slice 2: static calls and returns. */
public class Calls {
    static int fib(int n) {
        return n < 2 ? n : fib(n - 1) + fib(n - 2);
    }

    static int ack(int m, int n) {
        if (m == 0) return n + 1;
        if (n == 0) return ack(m - 1, 1);
        return ack(m - 1, ack(m, n - 1));
    }

    static int many(int a, int b, int c, int d, int e, int f, int g) {
        return a - 2 * b + 3 * c - 4 * d + 5 * e - 6 * f + 7 * g;
    }

    static long lid(long v, int add) {
        long r = v;                    // lload/lstore/lreturn (no ladd yet)
        return r;
    }

    static int mixed(long a, int b, long c) {
        return (int) a * 100 + b * 10 + (int) c;
    }

    static int depth(int n) {
        if (n == 0) return 0;
        return 1 + depth(n - 1);
    }

    static void hello() {
        Out.printChar('h');
        Out.printChar('i');
        Out.println();
    }

    static double dpass(double d) {
        return d;
    }

    static Object nothing(Object o) {
        return o;
    }

    static int sum3(int a, int b, int c) { return a + b + c; }

    public static void main(String[] args) {
        hello();
        Out.println(fib(15));
        Out.println(ack(2, 3));
        Out.println(many(1, 2, 3, 4, 5, 6, 7));
        Out.println((int) lid(0x100000005L, 3));
        Out.println(mixed(1L, 2, 3L));
        Out.println(depth(100));
        double d = dpass(2.5);
        Out.println(nothing(null) == null ? 1 : 0);
        Out.println(sum3(sum3(1, 2, 3), sum3(4, 5, 6), sum3(7, 8, 9)));
        int acc = 0;
        for (int i = 0; i < 20; i++) acc += sum3(i, i, i);
        Out.println(acc);
    }
}
