// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
import tinyjvm.Out;

/** Step 5 slice 3: arrays of every element type, arraylength, nested arrays. */
public class Arrays {
    static int sum(int[] a) {
        int s = 0;
        for (int v : a) s += v;
        return s;
    }

    static void sort(int[] a) {
        for (int i = 0; i < a.length; i++)
            for (int j = a.length - 1; j > i; j--)
                if (a[j] < a[j - 1]) {
                    int t = a[j];
                    a[j] = a[j - 1];
                    a[j - 1] = t;
                }
    }

    public static void main(String[] args) {
        int[] a = new int[10];
        Out.println(a.length);
        Out.println(sum(a));                      // zero initialised
        for (int i = 0; i < a.length; i++) a[i] = (i * 7919) % 101 - 50;
        Out.println(sum(a));
        sort(a);
        for (int i = 0; i < a.length; i++) Out.println(a[i]);

        byte[] b = new byte[7];
        for (int i = 0; i < b.length; i++) b[i] = (byte) (i * 60);
        for (int i = 0; i < b.length; i++) Out.println(b[i]);
        b[3]++;
        Out.println(b[3] + b[2] + b[4]);

        char[] c = new char[5];
        c[0] = 'J'; c[1] = 'a'; c[2] = 'v'; c[3] = 'a'; c[4] = (char) 0xFFFF;
        for (int i = 0; i < 4; i++) Out.printChar(c[i]);
        Out.println();
        Out.println(c[4]);

        short[] s = new short[3];
        s[0] = -2; s[1] = 32767; s[2] = (short) 40000;
        Out.println(s[0] + s[1] + s[2]);

        boolean[] z = new boolean[9];
        z[2] = true; z[8] = true;
        int bits = 0;
        for (int i = 0; i < z.length; i++) if (z[i]) bits |= 1 << i;
        Out.println(bits);

        long[] l = new long[4];
        l[1] = 0x1234567890L;
        l[2] = -5;
        Out.println((int) l[1]);
        Out.println((int) l[2]);
        Out.println((int) l[0]);

        float[] f = new float[2];
        f[1] = 2.5f;
        double[] d = new double[3];
        d[2] = 1.0;
        float g = f[1];
        double e = d[2];
        Out.println(f.length + d.length);

        int[][] m = new int[4][];
        for (int i = 0; i < m.length; i++) {
            m[i] = new int[i + 1];
            for (int j = 0; j <= i; j++) m[i][j] = i * 10 + j;
        }
        int t = 0;
        for (int i = 0; i < m.length; i++) t += sum(m[i]) * (i + 1);
        Out.println(t);
        Out.println(m[3][2]);

        Object[] o = new Object[3];
        o[1] = a;
        Out.println(o[0] == null ? 1 : 0);
        Out.println(o[1] == a ? 1 : 0);

        int[] big = new int[3000];
        for (int i = 0; i < big.length; i++) big[i] = i;
        Out.println(sum(big));
    }
}
