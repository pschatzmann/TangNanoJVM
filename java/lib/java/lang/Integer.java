// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package java.lang;

/** Runtime-library version (boxing caches -128..127 like the JDK, filled lazily). */
public final class Integer extends Number implements Comparable<Integer> {
    public static final int MIN_VALUE = 0x80000000;
    public static final int MAX_VALUE = 0x7fffffff;
    public static final int SIZE = 32;
    public static final int BYTES = 4;

    private static Integer[] cache;
    private final int value;

    public Integer(int value) {
        this.value = value;
    }

    public static Integer valueOf(int i) {
        if (i < -128 || i > 127) return new Integer(i);
        if (cache == null) cache = new Integer[256];
        Integer c = cache[i + 128];
        if (c == null) cache[i + 128] = c = new Integer(i);
        return c;
    }

    public static Integer valueOf(String s) {
        return valueOf(parseInt(s, 10));
    }

    public int intValue() {
        return value;
    }

    public long longValue() {
        return value;
    }

    public float floatValue() {
        return value;
    }

    public double doubleValue() {
        return value;
    }

    public int hashCode() {
        return value;
    }

    public static int hashCode(int i) {
        return i;
    }

    public boolean equals(Object o) {
        return o instanceof Integer && ((Integer) o).value == value;
    }

    public int compareTo(Integer o) {
        return compare(value, o.value);
    }

    public static int compare(int a, int b) {
        return a < b ? -1 : a == b ? 0 : 1;
    }

    public String toString() {
        return toString(value);
    }

    public static String toString(int i) {
        return toString(i, 10);
    }

    public static String toString(int i, int radix) {
        if (radix < 2 || radix > 36) radix = 10;
        char[] c = new char[33];
        int p = 33;
        boolean neg = i < 0;
        if (!neg) i = -i;                    // negative digits: MIN_VALUE works
        do {
            c[--p] = Character.forDigit(-(i % radix), radix);
            i /= radix;
        } while (i != 0);
        if (neg) c[--p] = '-';
        return new String(String.copy(c, p, 33 - p), true);
    }

    public static String toHexString(int i) {
        return unsigned(i, 4);
    }

    public static String toOctalString(int i) {
        return unsigned(i, 3);
    }

    public static String toBinaryString(int i) {
        return unsigned(i, 1);
    }

    private static String unsigned(int i, int shift) {
        char[] c = new char[32];
        int p = 32;
        do {
            c[--p] = Character.forDigit(i & ((1 << shift) - 1), 1 << shift);
            i >>>= shift;
        } while (i != 0);
        return new String(String.copy(c, p, 32 - p), true);
    }

    public static int parseInt(String s) {
        return parseInt(s, 10);
    }

    public static int parseInt(String s, int radix) {
        if (s == null) throw new NumberFormatException("null");
        int n = s.length();
        int i = 0;
        boolean neg = false;
        if (n > 0 && (s.charAt(0) == '-' || s.charAt(0) == '+')) {
            neg = s.charAt(0) == '-';
            i = 1;
        }
        if (i == n) throw new NumberFormatException("For input string: \"" + s + "\"");
        int limit = neg ? MIN_VALUE : -MAX_VALUE;
        int r = 0;                           // accumulated negatively
        for (; i < n; i++) {
            int d = Character.digit(s.charAt(i), radix);
            if (d < 0 || r < limit / radix || r * radix < limit + d) {
                throw new NumberFormatException("For input string: \"" + s + "\"");
            }
            r = r * radix - d;
        }
        return neg ? r : -r;
    }

    public static int signum(int i) {
        return (i >> 31) | (-i >>> 31);
    }

    public static int abs(int i) {
        return i < 0 ? -i : i;
    }

    public static int max(int a, int b) {
        return a >= b ? a : b;
    }

    public static int min(int a, int b) {
        return a <= b ? a : b;
    }

    public static int sum(int a, int b) {
        return a + b;
    }

    public static int bitCount(int i) {
        i = i - ((i >>> 1) & 0x55555555);
        i = (i & 0x33333333) + ((i >>> 2) & 0x33333333);
        i = (i + (i >>> 4)) & 0x0f0f0f0f;
        return (i * 0x01010101) >>> 24;
    }

    public static int numberOfLeadingZeros(int i) {
        if (i == 0) return 32;
        int n = 0;
        while (i > 0) {
            i <<= 1;
            n++;
        }
        return n;
    }

    public static int numberOfTrailingZeros(int i) {
        if (i == 0) return 32;
        int n = 0;
        while ((i & 1) == 0) {
            i >>>= 1;
            n++;
        }
        return n;
    }

    public static int highestOneBit(int i) {
        return i == 0 ? 0 : MIN_VALUE >>> numberOfLeadingZeros(i);
    }

    public static int lowestOneBit(int i) {
        return i & -i;
    }

    public static int reverseBytes(int i) {
        return (i << 24) | ((i & 0xff00) << 8) | ((i >>> 8) & 0xff00) | (i >>> 24);
    }
}
