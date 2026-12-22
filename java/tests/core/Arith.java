// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
import tinyjvm.Out;

/** Step 5 slice 1: constants, locals, int arithmetic, conversions, stack ops. */
public class Arith {
    public static void main(String[] args) {
        int a = 12345, b = -678, z = 0, one = 1;
        Out.println(a + b);
        Out.println(a - b);
        Out.println(a * b);
        Out.println(a / b);
        Out.println(a % b);
        Out.println(-a / 7);
        Out.println(-a % 7);
        Out.println(a / -7);
        Out.println(a % -7);
        Out.println(z / a);

        int min = Integer.MIN_VALUE, max = Integer.MAX_VALUE, m1 = -1;
        Out.println(min);
        Out.println(max);
        Out.println(max + one);
        Out.println(min - one);
        Out.println(min / m1);
        Out.println(min % m1);
        Out.println(min * m1);
        Out.println(max * max);
        Out.println(-min);
        Out.println(123456789 * 987654321);

        Out.println(a << 3);
        Out.println(b >> 2);
        Out.println(b >>> 2);
        Out.println(a << 33);          // shift count masked to 5 bits
        Out.println(b >> -1);
        Out.println(b >>> 31);
        Out.println(a & b);
        Out.println(a | b);
        Out.println(a ^ b);
        Out.println(~a);
        Out.println(-b);

        int big = 200, neg = -1, wide = 40000;
        Out.println((byte) big);
        Out.println((char) neg);
        Out.println((short) wide);
        Out.println((byte) -129);

        // constants of every size: iconst, bipush, sipush, ldc
        Out.println(-1);
        Out.println(5);
        Out.println(100);
        Out.println(-128);
        Out.println(32767);
        Out.println(-32768);
        Out.println(65536);
        Out.println(-2000000000);

        // dup (x = y = v), iinc and its wide form
        int x, y;
        x = y = 77;
        Out.println(x + y);
        int i = 10;
        i++;
        i += 100;
        i -= 3;
        Out.println(i);
        i += 1000;                     // wide iinc
        i -= 30000;
        Out.println(i);

        // long locals and conversions (printed through l2i)
        long l = 0x123456789L;         // ldc2_w
        Out.println((int) l);
        long p, q;
        p = q = 1L;                    // lconst_1, dup2
        Out.println((int) p + (int) q);
        long w = b;                    // i2l
        Out.println((int) w);
        long zero = 0L;
        Out.println((int) zero);

        // double/float constants only move through the stack (no FPU yet)
        double d = 1.0;
        float f = 2.0f;
        double d2 = 3.25;
        float f2 = 1.5f;
        Out.println(7);

        // iterative fibonacci and a small checksum loop
        int fa = 0, fb = 1;
        for (int k = 0; k < 40; k++) {
            int t = fa + fb;
            fa = fb;
            fb = t;
        }
        Out.println(fa);
        int h = 5381;
        for (int k = 0; k < 100; k++) h = (h * 33) ^ k;
        Out.println(h);
    }
}
