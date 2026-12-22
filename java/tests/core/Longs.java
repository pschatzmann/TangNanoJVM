// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
import tinyjvm.Out;

/** long arithmetic: opcodes trapped to tinyjvm.Rt. */
public class Longs {
    static long sval = 0x123456789abcdefL;
    long fval;

    static long fact(int n) {
        long r = 1;
        for (int i = 2; i <= n; i++) r *= i;
        return r;
    }

    public static void main(String[] args) {
        long a = 4000000000L, b = -3, c = Long.MIN_VALUE, d = Long.MAX_VALUE;
        Out.println(a + a);
        Out.println(a - 5000000000L);
        Out.println(-a);
        Out.println(a * b);
        Out.println(a * a);
        Out.println(0xFFFFFFFFL * 0xFFFFFFFFL);
        Out.println(a / b);
        Out.println(a % b);
        Out.println(-a / 7);
        Out.println(-a % 7);
        Out.println(c / -1);
        Out.println(c % -1);
        Out.println(d / 1000000007L);
        Out.println(d + 1);
        Out.println(a << 3);
        Out.println(a << 40);
        Out.println(b >> 1);
        Out.println(b >> 33);
        Out.println(b >>> 1);
        Out.println(b >>> 60);
        Out.println(a >> -60);
        Out.println(a & 0xF0F0F0F0F0L);
        Out.println(a | 0x1234567800000000L);
        Out.println(a ^ b);
        Out.println((int) (a * 3));
        Out.println((long) -7);
        Out.println(a < b ? 1 : 0);
        Out.println(b < a ? 1 : 0);
        Out.println(a == 4000000000L ? 1 : 0);
        Out.println(c < d ? 1 : 0);
        Out.println(fact(20));
        Out.println(sval);
        Longs o = new Longs();
        o.fval = sval * 3;
        Out.println(o.fval);
        long[] arr = {1, -1, a};
        long sum = 0;
        for (long v : arr) sum += v;
        Out.println(sum);
    }
}
