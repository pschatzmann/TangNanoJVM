// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package java.lang;

import tinyjvm.FloatText;

/** Runtime-library version: float arithmetic is soft float (tinyjvm.Rt traps). */
public final class Float extends Number implements Comparable<Float> {
    public static final float POSITIVE_INFINITY = 1.0f / 0.0f;
    public static final float NEGATIVE_INFINITY = -1.0f / 0.0f;
    public static final float NaN = 0.0f / 0.0f;
    public static final float MAX_VALUE = 3.4028235e+38f;
    public static final float MIN_NORMAL = 1.17549435E-38f;
    public static final float MIN_VALUE = 1.4e-45f;
    public static final int MAX_EXPONENT = 127;
    public static final int MIN_EXPONENT = -126;
    public static final int SIZE = 32;
    public static final int BYTES = 4;

    private final float value;

    public Float(float value) {
        this.value = value;
    }

    public Float(double value) {
        this.value = (float) value;
    }

    public Float(String s) {
        this.value = parseFloat(s);
    }

    /** The IEEE bits (a no-op on the core: a float is held as its bits). */
    public static native int floatToRawIntBits(float f);

    /** The float with these IEEE bits (a no-op on the core). */
    public static native float intBitsToFloat(int bits);

    public static int floatToIntBits(float f) {
        return isNaN(f) ? 0x7fc00000 : floatToRawIntBits(f);
    }

    public static String toString(float f) {
        return FloatText.toString(floatToRawIntBits(f));
    }

    public static float parseFloat(String s) {
        if (s == null) throw new NullPointerException();
        return intBitsToFloat(FloatText.parse(s));
    }

    public static Float valueOf(float f) {
        return new Float(f);
    }

    public static Float valueOf(String s) {
        return new Float(parseFloat(s));
    }

    public static boolean isNaN(float f) {
        return f != f;
    }

    public static boolean isInfinite(float f) {
        return f == POSITIVE_INFINITY || f == NEGATIVE_INFINITY;
    }

    public static boolean isFinite(float f) {
        return (floatToRawIntBits(f) & 0x7f800000) != 0x7f800000;
    }

    public static int compare(float a, float b) {
        if (a < b) return -1;
        if (a > b) return 1;
        int x = floatToIntBits(a), y = floatToIntBits(b);   // -0 < +0, NaN last
        return x == y ? 0 : (x < y ? -1 : 1);
    }

    public static int hashCode(float f) {
        return floatToIntBits(f);
    }

    public static float sum(float a, float b) {
        return a + b;
    }

    public static float max(float a, float b) {
        return Math.max(a, b);
    }

    public static float min(float a, float b) {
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
        return value;
    }

    public double doubleValue() {
        return value;
    }

    public int compareTo(Float o) {
        return compare(value, o.value);
    }

    public int hashCode() {
        return floatToIntBits(value);
    }

    public boolean equals(Object o) {
        return o instanceof Float && floatToIntBits(((Float) o).value) == floatToIntBits(value);
    }

    public String toString() {
        return toString(value);
    }
}
