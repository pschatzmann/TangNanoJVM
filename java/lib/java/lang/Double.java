// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package java.lang;

/**
 * Runtime-library version. On the core a double is held as a float (single
 * precision, {float bits, 0} in its two slots), so values, text and
 * arithmetic are those of float; the long bits are proper IEEE double bits
 * of that value, so hashCode/equals agree with the JDK for such values.
 */
public final class Double extends Number implements Comparable<Double> {
    public static final double POSITIVE_INFINITY = 1.0 / 0.0;
    public static final double NEGATIVE_INFINITY = -1.0 / 0.0;
    public static final double NaN = 0.0 / 0.0;
    public static final double MAX_VALUE = Float.MAX_VALUE;     // float range on the core
    public static final double MIN_VALUE = Float.MIN_VALUE;
    public static final double MIN_NORMAL = Float.MIN_NORMAL;
    public static final int SIZE = 64;
    public static final int BYTES = 8;

    private final double value;

    public Double(double value) {
        this.value = value;
    }

    public Double(String s) {
        this.value = parseDouble(s);
    }

    // the two slots of d as a long: {float bits, 0} (no-op natives)
    private static native long raw(double d);

    private static native double fromRaw(long l);

    public static long doubleToRawLongBits(double d) {
        int f = (int) raw(d);
        int sign = f & 0x80000000;
        int e = (f >>> 23) & 0xFF;
        int m = f & 0x7FFFFF;
        int hi, lo;
        if (e == 255) {
            hi = sign | 0x7FF00000 | (m >>> 3);
            lo = m << 29;
        } else if (e == 0 && m == 0) {
            hi = sign;
            lo = 0;
        } else {
            int de = e + 896;                         // 1023 - 127
            if (e == 0) {                              // subnormal float: normal double
                de = 897;
                while ((m & 0x800000) == 0) {
                    m <<= 1;
                    de--;
                }
                m &= 0x7FFFFF;
            }
            hi = sign | (de << 20) | (m >>> 3);
            lo = m << 29;
        }
        return ((long) hi << 32) | (lo & 0xFFFFFFFFL);
    }

    public static long doubleToLongBits(double d) {
        return isNaN(d) ? 0x7ff8000000000000L : doubleToRawLongBits(d);
    }

    public static double longBitsToDouble(long bits) {
        int hi = (int) (bits >>> 32), lo = (int) bits;
        int sign = hi & 0x80000000;
        int de = (hi >>> 20) & 0x7FF;
        int f;
        if (de == 0x7FF) {
            f = ((hi & 0xFFFFF) | lo) == 0 ? sign | 0x7f800000 : 0x7fc00000;
        } else if (de == 0) {
            f = sign;                                  // far below the float range
        } else {
            // 1 + 29 mantissa bits and a sticky bit, rounded to float by Rt
            int m = (1 << 29) | ((hi & 0xFFFFF) << 9) | (lo >>> 23) | ((lo & 0x7FFFFF) != 0 ? 1 : 0);
            f = tinyjvm.Rt.fround(sign, de - 896, m);
        }
        return fromRaw(f & 0xFFFFFFFFL);
    }

    public static String toString(double d) {
        return Float.toString((float) d);
    }

    public static double parseDouble(String s) {
        return Float.parseFloat(s);
    }

    public static Double valueOf(double d) {
        return new Double(d);
    }

    public static Double valueOf(String s) {
        return new Double(parseDouble(s));
    }

    public static boolean isNaN(double d) {
        return d != d;
    }

    public static boolean isInfinite(double d) {
        return d == POSITIVE_INFINITY || d == NEGATIVE_INFINITY;
    }

    public static boolean isFinite(double d) {
        return !isNaN(d) && !isInfinite(d);
    }

    public static int compare(double a, double b) {
        if (a < b) return -1;
        if (a > b) return 1;
        long x = doubleToLongBits(a), y = doubleToLongBits(b);
        return x == y ? 0 : (x < y ? -1 : 1);
    }

    public static int hashCode(double d) {
        long b = doubleToLongBits(d);
        return (int) (b ^ (b >>> 32));
    }

    public static double sum(double a, double b) {
        return a + b;
    }

    public static double max(double a, double b) {
        return Math.max(a, b);
    }

    public static double min(double a, double b) {
        return Math.min(a, b);
    }

    public boolean isNaN() {
        return isNaN(value);
    }

    public boolean isInfinite() {
        return isInfinite(value);
    }

    public int intValue() {
        return (int) value;
    }

    public long longValue() {
        return (long) value;
    }

    public float floatValue() {
        return (float) value;
    }

    public double doubleValue() {
        return value;
    }

    public int compareTo(Double o) {
        return compare(value, o.value);
    }

    public int hashCode() {
        return hashCode(value);
    }

    public boolean equals(Object o) {
        return o instanceof Double && doubleToLongBits(((Double) o).value) == doubleToLongBits(value);
    }

    public String toString() {
        return toString(value);
    }
}
