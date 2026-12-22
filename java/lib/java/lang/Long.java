// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package java.lang;

/** Runtime-library version (long arithmetic runs as tinyjvm.Rt traps, so it is slow). */
public final class Long extends Number implements Comparable<Long> {
    public static final long MIN_VALUE = 0x8000000000000000L;
    public static final long MAX_VALUE = 0x7fffffffffffffffL;
    public static final int SIZE = 64;
    public static final int BYTES = 8;

    private static Long[] cache;
    private final long value;

    public Long(long value) {
        this.value = value;
    }

    public static Long valueOf(long l) {
        if (l < -128 || l > 127) return new Long(l);
        int i = (int) l + 128;
        if (cache == null) cache = new Long[256];
        Long c = cache[i];
        if (c == null) cache[i] = c = new Long(l);
        return c;
    }

    public static Long valueOf(String s) {
        return valueOf(parseLong(s, 10));
    }

    public int intValue() {
        return (int) value;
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
        return hashCode(value);
    }

    public static int hashCode(long l) {
        return (int) l ^ (int) (l >>> 32);
    }

    public boolean equals(Object o) {
        return o instanceof Long && ((Long) o).value == value;
    }

    public int compareTo(Long o) {
        return compare(value, o.value);
    }

    public static int compare(long a, long b) {
        return a < b ? -1 : a == b ? 0 : 1;
    }

    public String toString() {
        return toString(value);
    }

    public static String toString(long l) {
        return toString(l, 10);
    }

    public static String toString(long l, int radix) {
        if (l == (int) l) return Integer.toString((int) l, radix);
        if (radix < 2 || radix > 36) radix = 10;
        char[] c = new char[65];
        int p = 65;
        boolean neg = l < 0;
        if (!neg) l = -l;
        do {
            c[--p] = Character.forDigit(-(int) (l % radix), radix);
            l /= radix;
        } while (l != 0);
        if (neg) c[--p] = '-';
        return new String(String.copy(c, p, 65 - p), true);
    }

    public static String toHexString(long l) {
        int hi = (int) (l >>> 32);
        String lo = Integer.toHexString((int) l);
        if (hi == 0) return lo;
        return Integer.toHexString(hi) + "00000000".substring(lo.length()) + lo;
    }

    public static long parseLong(String s) {
        return parseLong(s, 10);
    }

    public static long parseLong(String s, int radix) {
        if (s == null) throw new NumberFormatException("null");
        int n = s.length();
        int i = 0;
        boolean neg = false;
        if (n > 0 && (s.charAt(0) == '-' || s.charAt(0) == '+')) {
            neg = s.charAt(0) == '-';
            i = 1;
        }
        if (i == n) throw new NumberFormatException("For input string: \"" + s + "\"");
        long limit = neg ? MIN_VALUE : -MAX_VALUE;
        long multmin = limit / radix;
        long r = 0;                          // accumulated negatively
        for (; i < n; i++) {
            int d = Character.digit(s.charAt(i), radix);
            if (d < 0 || r < multmin || r * radix < limit + d) {
                throw new NumberFormatException("For input string: \"" + s + "\"");
            }
            r = r * radix - d;
        }
        return neg ? r : -r;
    }

    public static long abs(long l) {
        return l < 0 ? -l : l;
    }

    public static long max(long a, long b) {
        return a >= b ? a : b;
    }

    public static long min(long a, long b) {
        return a <= b ? a : b;
    }

    public static long sum(long a, long b) {
        return a + b;
    }

    public static int signum(long l) {
        return l < 0 ? -1 : l == 0 ? 0 : 1;
    }
}
