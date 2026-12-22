// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
import tinyjvm.Out;

/** Exceptions: athrow, handlers across frames, finally, runtime errors as exceptions. */
public class Exceptions {
    static class MyException extends RuntimeException {
        int code;

        MyException(int code) {
            this.code = code;
        }
    }

    static class Other extends Exception {}

    static int depth(int n) {
        if (n == 0) throw new MyException(42);
        return depth(n - 1) + 1;
    }

    static int withFinally(int x) {
        try {
            if (x > 0) throw new IllegalStateException();
            return 1;
        } catch (IllegalStateException e) {
            return 2;
        } finally {
            Out.println(100 + x);
        }
    }

    static void checked(boolean b) throws Other {
        if (b) throw new Other();
    }

    public static void main(String[] args) {
        try {
            depth(5);
            Out.println(-1);
        } catch (MyException e) {
            Out.println(e.code);
        }
        Out.println(withFinally(0));
        Out.println(withFinally(3));
        int zero = 0;
        try {
            Out.println(10 / zero);
        } catch (ArithmeticException e) {
            Out.println(1);
        }
        int[] a = new int[2];
        try {
            a[5] = 1;
        } catch (IndexOutOfBoundsException e) {   // superclass of the thrown one
            Out.println(2);
        }
        MyException o = null;
        try {
            Out.println(o.code);
        } catch (NullPointerException e) {
            Out.println(3);
        }
        try {
            Object s = a;
            Out.println(((Integer) s).intValue());
        } catch (ClassCastException e) {
            Out.println(4);
        } catch (RuntimeException e) {
            Out.println(-4);
        }
        try {
            checked(false);
            checked(true);
        } catch (Other e) {
            Out.println(5);
        }
        int count = 0;
        for (int i = 0; i < 4; i++) {
            try {
                try {
                    if (i % 2 == 0) throw new MyException(i);
                    count += 10;
                } finally {
                    count++;
                }
            } catch (MyException e) {
                count += 100 * e.code;
            }
        }
        Out.println(count);
        try {
            throw null;
        } catch (NullPointerException e) {
            Out.println(6);
        }
        long big = 1L << 40;
        try {
            Out.println(big / (big - big));
        } catch (ArithmeticException e) {
            Out.println(7);
        }
    }
}
