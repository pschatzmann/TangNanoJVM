// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// Class-loader test input (step 4): exercises every table the loader builds.
public class LoaderTest implements Runnable, Comparable<LoaderTest> {
    // instance fields of every type (slot layout, reference bitmap)
    boolean z; byte b; char c; short s; int i; long j; float f; double d;
    Object ref; int[] ints; String str; LoaderTest[][] grid;

    // statics, with and without ConstantValue
    static int counter;
    static long total;
    static Object lock = new Object();
    static final int MAGIC = 0x12345678;
    static final long BIG = 0x123456789ABCDEFL;
    static final float PI_F = 3.14159f;
    static final String NAME = "LoaderTest \u00e9\u4e2d\ud83d\ude00";
    // double constants covering the binary64 -> binary32 conversion cases
    static final double D_TENTH = 0.1;
    static final double D_HALF_EVEN = 1.0000000596046448;        // tie: rounds to even
    static final double D_MAX = 3.4028234663852886e38;           // Float.MAX_VALUE
    static final double D_OVER = 3.4028235677973366e38;          // rounds to infinity
    static final double D_HUGE = 1e300;
    static final double D_DENORM = 1e-40;
    static final double D_MIN = 1.401298464324817e-45;           // Float.MIN_VALUE
    static final double D_HALF_MIN = 7.006492321624085e-46;      // tie below MIN: 0
    static final double D_ABOVE_HALF_MIN = 7.1e-46;              // rounds up to MIN
    static final double D_TINY = 1e-300;
    static final double D_NEG_ZERO = -0.0;
    static final double D_NAN = Double.NaN;
    static final double D_NEG_INF = Double.NEGATIVE_INFINITY;
    static final double D_DENORM_CARRY = 1.1754942807573643e-38; // rounds up to MIN_NORMAL

    static {
        counter = MAGIC >> 4;
    }

    public LoaderTest() { str = NAME; }

    public void run() { counter++; }

    public int compareTo(LoaderTest o) { return i - o.i; }

    static native int nativeAdd(int a, long b, double c, Object d);

    synchronized long mix(int a, long b, float c, double d, int[] e, String[][] g, char h) {
        return a + b + (long) c + (long) d + e.length + g.length + h;
    }

    static int sw(int k) {
        switch (k) {
            case 0: return 10;
            case 1: return 11;
            case 2: return 12;
            case 3: return 13;
            case 4: return 14;
            default: break;
        }
        switch (k) {
            case 100: return 1;
            case -7: return 2;
            case 100000: return 3;
            default: return 0;
        }
    }

    static int guarded(int[] a, int k) {
        try {
            return a[k] / k;
        } catch (ArithmeticException e) {
            return -1;
        } catch (ArrayIndexOutOfBoundsException | NullPointerException e) {
            return -2;
        } finally {
            counter++;
        }
    }

    static double sum() {
        return D_TENTH + D_HALF_EVEN + D_MAX + D_OVER + D_HUGE + D_DENORM + D_MIN + D_HALF_MIN
             + D_ABOVE_HALF_MIN + D_TINY + D_NEG_ZERO + D_NAN + D_NEG_INF + D_DENORM_CARRY
             + BIG + PI_F + total;
    }

    interface Shape { double area(); }

    static abstract class Base implements Shape {
        abstract int sides();
        public String toString() { return "sides " + sides(); }
    }

    static class Square extends Base {
        double side;
        Square(double s) { side = s; }
        int sides() { return 4; }
        public double area() { return side * side; }
    }
}
