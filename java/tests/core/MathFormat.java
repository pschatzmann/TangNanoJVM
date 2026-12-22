// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann

/** Math functions (within float precision: doubles are floats), time, String.format. */
public class MathFormat {
    static boolean near(double a, double b) {
        double d = a - b;
        if (d < 0) d = -d;
        double m = b < 0 ? -b : b;
        return d <= 2e-5 * (m > 1 ? m : 1);
    }

    static void check(String name, double got, double want) {
        System.out.print(near(got, want) ? "" : name + "=" + got + " (" + want + ") ");
    }

    public static void main(String[] args) {
        check("sin", Math.sin(0.5), 0.479425538604203);
        check("sin2", Math.sin(10), -0.5440211108893698);
        check("cos", Math.cos(1), 0.5403023058681398);
        check("tan", Math.tan(0.7), 0.8422883804630794);
        check("atan", Math.atan(2), 1.1071487177940904);
        check("atan2", Math.atan2(-1, -1), -2.356194490192345);
        check("asin", Math.asin(0.3), 0.3046926540153975);
        check("acos", Math.acos(-0.2), 1.7721542475852274);
        check("exp", Math.exp(2.5), 12.182493960703473);
        check("log", Math.log(10), 2.302585092994046);
        check("log10", Math.log10(12345), 4.091491094267951);
        check("pow", Math.pow(2, 0.5), 1.4142135623730951);
        check("pow2", Math.pow(-3, 3), -27);
        check("cbrt", Math.cbrt(-27), -3);
        check("sinh", Math.sinh(1), 1.1752011936438014);
        check("tanh", Math.tanh(0.5), 0.46211715726000974);
        double r = Math.random();
        System.out.println("math " + (r >= 0 && r < 1) + " " + Double.isNaN(Math.log(-1))
                + " " + Math.pow(2, 10) + " " + Math.exp(0) + " " + Math.atan2(0, -1) * 0);
        long t0 = System.currentTimeMillis(), n0 = System.nanoTime();
        int spin = 0;
        for (int i = 0; i < 2000; i++) spin += i;
        System.out.println("time " + (System.currentTimeMillis() >= t0) + " " + (System.nanoTime() > n0) + " " + spin);
        System.out.println(String.format("[%5d|%-5d|%05d|%x|%X|%o|%+d|%,d]", 42, 42, 42, 255, 255, 8, 7, 1234567));
        System.out.println(String.format("[%s|%10s|%-6s|%c|%b|%%|%.3s]", "ab", "right", "left", 'z', true, "abcdef"));
        System.out.printf("[%.2f|%8.3f|%e|%.1e|%g]%n", 3.25, -1.5, 1234.5, 0.000123, 0.5);
        System.out.println(String.format("%2$s-%1$s %3$d", "a", "b", 9) + " " + String.format("%08.2f", -3.5));
    }
}
