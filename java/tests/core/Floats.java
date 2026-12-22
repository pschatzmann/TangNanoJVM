// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann

/**
 * float arithmetic (soft float in tinyjvm.Rt), conversions, comparisons,
 * Float.toString / parseFloat, Math, and double with values that float
 * holds exactly (double is single precision on the core).
 */
public class Floats {
    static float sf = 2.5f;
    float field = -0.75f;

    static float poly(float x) {
        return 3.0f * x * x - 2.0f * x + 0.5f;
    }

    public static void main(String[] args) {
        float a = 1.0f / 3.0f, b = 0.1f, c = -7.25f;
        System.out.println(a + " " + b + " " + c + " " + (a + b) + " " + (a * c) + " " + (c / b) + " " + (c % 2.0f));
        System.out.println((b + 0.2f) + " " + (1e10f * 3.0f) + " " + 1.0e-5f + " " + 123456.78f + " " + 1.0e7f);
        System.out.println(Float.MAX_VALUE + " " + Float.MIN_VALUE + " " + (1.0f / 0.0f) + " " + (-1.0f / 0.0f) + " " + (0.0f / 0.0f) + " " + (-0.0f));
        System.out.println(poly(1.5f) + " " + poly(-2.0f) + " " + sf * new Floats().field);
        // conversions
        int i = (int) 3.99f, j = (int) -3.99f, k = (int) 1e20f;
        long l = (long) -1.5e12f;
        System.out.println(i + " " + j + " " + k + " " + l + " " + (float) 16777217 + " " + (float) -123456789L + " " + (int) Float.NaN);
        // comparisons
        float nan = Float.NaN;
        System.out.println((a < b) + " " + (a > b) + " " + (nan < 1) + " " + (nan > 1) + " " + (nan == nan) + " " + (0.0f == -0.0f)
                + " " + Float.compare(0.0f, -0.0f) + " " + Float.isNaN(nan) + " " + Float.compare(nan, 1.0f));
        // text
        System.out.println(Float.parseFloat("3.14159") + " " + Float.parseFloat("-1e-3") + " " + Float.valueOf("  42 ")
                + " " + Float.parseFloat("1.17549435E-38") + " " + Integer.toHexString(Float.floatToIntBits(0.1f)));
        try {
            Float.parseFloat("1.2.3");
        } catch (NumberFormatException e) {
            System.out.println("bad number");
        }
        // Math
        System.out.println((float) Math.sqrt(2.0f) == 1.4142135f);
        System.out.println((float) Math.sqrt(2.0) + " " + Math.abs(-2.5f) + " " + Math.floor(-2.5f) + " " + Math.ceil(-2.5f)
                + " " + Math.round(2.5f) + " " + Math.round(-2.5f) + " " + Math.max(1.5f, -3f) + " " + Math.min(1.5f, -3f));
        // arrays and loops
        float[] v = new float[8];
        float sum = 0;
        for (int n = 0; n < v.length; n++) {
            v[n] = n * 0.5f;
            sum += v[n] * v[n];
        }
        System.out.println(sum + " " + v[7]);
        // double, exactly representable values
        double d = 1.5, e = 2.25;
        double[] dv = {0.5, 0.25, 8.0};
        System.out.println((d * e) + " " + (d + e) + " " + (e / d) + " " + (d - e) + " " + dv[2] / dv[1] + " " + (int) (e * 4) + " " + (d < e)
                + " " + Double.valueOf(0.375).hashCode() + " " + Long.toHexString(Double.doubleToLongBits(-2.5)));
    }
}
