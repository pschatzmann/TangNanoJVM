// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package java.lang;

/** Runtime-library version: int and long methods only (no floating point yet). */
public final class Math {
    private Math() {}

    public static int abs(int a) {
        return a < 0 ? -a : a;
    }

    public static long abs(long a) {
        return a < 0 ? -a : a;
    }

    public static int max(int a, int b) {
        return a >= b ? a : b;
    }

    public static long max(long a, long b) {
        return a >= b ? a : b;
    }

    public static int min(int a, int b) {
        return a <= b ? a : b;
    }

    public static long min(long a, long b) {
        return a <= b ? a : b;
    }

    public static int floorDiv(int a, int b) {
        int q = a / b;
        return (a % b != 0 && (a ^ b) < 0) ? q - 1 : q;
    }

    public static int floorMod(int a, int b) {
        int r = a % b;
        return (r != 0 && (r ^ b) < 0) ? r + b : r;
    }

    public static int addExact(int a, int b) {
        int r = a + b;
        if (((a ^ r) & (b ^ r)) < 0) throw new ArithmeticException("integer overflow");
        return r;
    }

    public static int subtractExact(int a, int b) {
        int r = a - b;
        if (((a ^ b) & (a ^ r)) < 0) throw new ArithmeticException("integer overflow");
        return r;
    }

    public static int multiplyExact(int a, int b) {
        long r = (long) a * b;
        if ((int) r != r) throw new ArithmeticException("integer overflow");
        return (int) r;
    }

    public static int negateExact(int a) {
        if (a == Integer.MIN_VALUE) throw new ArithmeticException("integer overflow");
        return -a;
    }

    public static int toIntExact(long a) {
        if ((int) a != a) throw new ArithmeticException("integer overflow");
        return (int) a;
    }

    // ---------------------------------------------------------------- float / double
    // double is held as float on the core, so these work in float precision.

    public static final double PI = 3.141592653589793;
    public static final double E = 2.718281828459045;

    public static float abs(float a) {
        return Float.intBitsToFloat(Float.floatToRawIntBits(a) & 0x7FFFFFFF);
    }

    public static double abs(double a) {
        return abs((float) a);
    }

    public static float max(float a, float b) {
        if (a != a) return a;
        if (a == 0.0f && b == 0.0f) return Float.floatToRawIntBits(a) < 0 ? b : a;   // +0 > -0
        return a >= b ? a : b;
    }

    public static float min(float a, float b) {
        if (a != a) return a;
        if (a == 0.0f && b == 0.0f) return Float.floatToRawIntBits(a) < 0 ? a : b;
        return a <= b ? a : b;
    }

    public static double max(double a, double b) {
        return max((float) a, (float) b);
    }

    public static double min(double a, double b) {
        return min((float) a, (float) b);
    }

    /** Correctly rounded square root (integer digit-by-digit method). */
    public static float sqrt(float a) {
        int x = Float.floatToRawIntBits(a);
        if ((x << 1) == 0 || x == 0x7f800000) return a;          // +-0, +inf
        if (x < 0 || x > 0x7f800000) return Float.NaN;
        int e = (x >>> 23) & 0xFF;
        int m = x & 0x7FFFFF;
        if (e == 0) {                                            // subnormal: normalise
            e = 1;
            while (m < 0x800000) {
                m <<= 1;
                e--;
            }
        } else m |= 0x800000;
        int ex = e - 150;                                        // a = m * 2^ex
        if ((ex & 1) != 0) {
            m <<= 1;
            ex--;
        }
        int rem = 0, root = 0;
        for (int i = 12 + 14; i >= 0; i--) {                     // 13 pairs of m, 14 zero pairs
            int pair = i >= 14 ? (m >>> (2 * (i - 14))) & 3 : 0;
            rem = (rem << 2) | pair;
            int t = (root << 2) | 1;
            if (rem >= t) {
                rem -= t;
                root = (root << 1) | 1;
            } else root <<= 1;
        }
        return Float.intBitsToFloat(tinyjvm.Rt.fround(0, (ex >> 1) - 14 + 156, root | (rem != 0 ? 1 : 0)));
    }

    public static double sqrt(double a) {
        return sqrt((float) a);
    }

    // a with the fraction bits below 2^0 cleared (rounded toward zero)
    private static float trunc(float a) {
        int x = Float.floatToRawIntBits(a);
        int e = (x >>> 23) & 0xFF;
        if (e >= 150) return a;                                  // integral, inf, NaN
        if (e < 127) return Float.intBitsToFloat(x & 0x80000000);
        return Float.intBitsToFloat(x & ~((1 << (150 - e)) - 1));
    }

    public static float floor(float a) {
        float t = trunc(a);
        return t != a && a < 0 ? t - 1.0f : t;
    }

    public static float ceil(float a) {
        float t = trunc(a);
        if (t != a && a > 0) return t + 1.0f;
        return t == 0.0f && a < 0 ? -0.0f : t;
    }

    public static double floor(double a) {
        return floor((float) a);
    }

    public static double ceil(double a) {
        return ceil((float) a);
    }

    /** floor(a + 1/2) without the rounding error of the addition. */
    public static int round(float a) {
        int x = Float.floatToRawIntBits(a);
        int e = (x >>> 23) & 0xFF;
        if (e == 255 && (x & 0x7FFFFF) != 0) return 0;          // NaN
        if (e < 126) return 0;                                   // |a| < 0.5
        if (e >= 150) return (int) a;
        int m = (x & 0x7FFFFF) | 0x800000;
        int s = 150 - e, h = 1 << (s - 1);
        return x < 0 ? (h - m) >> s : (m + h) >> s;
    }

    public static long round(double a) {
        float f = (float) a;
        int e = (Float.floatToRawIntBits(f) >>> 23) & 0xFF;
        return e < 150 ? round(f) : (long) f;
    }

    public static float signum(float a) {
        return a > 0 ? 1.0f : a < 0 ? -1.0f : a;
    }

    public static double signum(double a) {
        return signum((float) a);
    }

    public static double toRadians(double deg) {
        return deg * (PI / 180.0);
    }

    public static double toDegrees(double rad) {
        return rad * (180.0 / PI);
    }

    public static double hypot(double x, double y) {
        return sqrt(x * x + y * y);
    }

    // ---- transcendental functions: range reduction and polynomials. On the
    // board a double is a float, so the results have float precision (about
    // 1e-7 relative); on the host they are good to about 1e-12.

    private static final double PI_2 = 1.5707963267948966;
    private static final double LN2 = 0.6931471805599453;
    private static final double SQRT2 = 1.4142135623730951;

    private static boolean bad(double x) {             // NaN or infinite
        return x != x || x - x != 0;
    }

    // sin (cos if c) of r in [-pi/4, pi/4]
    private static double kernel(double r, boolean c) {
        double z = r * r;
        if (c) return 1 - z / 2 + z * z * (1.0 / 24 - z * (1.0 / 720 - z * (1.0 / 40320 - z * (1.0 / 3628800 - z / 479001600))));
        return r * (1 - z * (1.0 / 6 - z * (1.0 / 120 - z * (1.0 / 5040 - z * (1.0 / 362880 - z / 39916800)))));
    }

    // sin (q = 0) or cos (q = 1) of x
    private static double sincos(double x, int q) {
        if (bad(x)) return Double.NaN;
        double k = floor(x / PI_2 + 0.5);
        double r = (x - k * 1.5707963267341256) - k * 6.077100506506192e-11;   // Cody-Waite
        int n = ((int) (long) k + q) & 3;
        double v = kernel(r, (n & 1) != 0);
        return n >= 2 ? -v : v;
    }

    public static double sin(double x) {
        return sincos(x, 0);
    }

    public static double cos(double x) {
        return sincos(x, 1);
    }

    public static double tan(double x) {
        return sin(x) / cos(x);
    }

    public static double atan(double x) {
        if (x != x) return x;
        boolean neg = x < 0;
        if (neg) x = -x;
        boolean inv = x > 1;
        if (inv) x = 1 / x;
        // atan(x) = 2 atan(x / (1 + sqrt(1 + x^2))): |t| <= 0.415
        double t = x / (1 + sqrt(1 + x * x));
        double z = t * t, s = 0;
        for (int k = 21; k >= 1; k -= 2) s = 1.0 / k - z * s;
        double a = 2 * t * s;
        if (inv) a = PI_2 - a;
        return neg ? -a : a;
    }

    public static double atan2(double y, double x) {
        if (x != x || y != y) return Double.NaN;
        boolean yPos = y > 0 || (y == 0 && 1 / y > 0);
        if (bad(y)) {                                      // y infinite
            double r = bad(x) ? (x > 0 ? PI / 4 : 3 * PI / 4) : PI_2;
            return yPos ? r : -r;
        }
        if (bad(x)) {                                      // x infinite, y finite
            if (x > 0) return yPos ? 0.0 : -0.0;
            return yPos ? PI : -PI;
        }
        if (x == 0) return y > 0 ? PI_2 : y < 0 ? -PI_2 : (1 / x < 0 ? (1 / y < 0 ? -PI : PI) : y);
        double a = atan(y / x);
        if (x > 0) return a;
        return yPos ? a + PI : a - PI;
    }

    public static double asin(double x) {
        if (x != x || x > 1 || x < -1) return Double.NaN;
        return atan2(x, sqrt(1 - x * x));
    }

    public static double acos(double x) {
        if (x != x || x > 1 || x < -1) return Double.NaN;
        return atan2(sqrt(1 - x * x), x);
    }

    // 2^k as a double (k in the double range)
    private static double pow2(int k) {
        if (k > 1023) return Double.POSITIVE_INFINITY;
        if (k < -1074) return 0;
        if (k < -1022) return pow2(k + 60) * 8.673617379884035e-19;   // 2^-60
        return Double.longBitsToDouble((long) (k + 1023) << 52);
    }

    public static double exp(double x) {
        if (x != x) return x;
        if (x > 710) return Double.POSITIVE_INFINITY;
        if (x < -746) return 0;
        double k = floor(x / LN2 + 0.5);
        double r = (x - k * 0.6931471803691238) - k * 1.9082149292705877e-10;
        double s = 1;
        for (int i = 13; i >= 1; i--) s = 1 + s * r / i;
        int ki = (int) k;
        if (ki > 1000) return s * pow2(ki - 1000) * pow2(1000);
        if (ki < -1000) return s * pow2(ki + 1000) * pow2(-1000);
        return s * pow2(ki);
    }

    public static double log(double x) {
        if (x != x || x < 0) return Double.NaN;
        if (x == 0) return Double.NEGATIVE_INFINITY;
        if (x - x != 0) return x;                          // +infinity
        int e = 0;
        while (x < 1e-300) {                               // subnormal: scale up
            x *= 1.152921504606847e18;                     // 2^60
            e -= 60;
        }
        long bits = Double.doubleToRawLongBits(x);
        e += (int) ((bits >>> 52) & 0x7FF) - 1023;
        double m = Double.longBitsToDouble((bits & 0xFFFFFFFFFFFFFL) | (1023L << 52));
        if (m > SQRT2) {
            m /= 2;
            e++;
        }
        double t = (m - 1) / (m + 1), z = t * t, s = 0;   // log m = 2 atanh t
        for (int k = 19; k >= 1; k -= 2) s = 1.0 / k + z * s;
        return e * LN2 + 2 * t * s;
    }

    public static double log10(double x) {
        return log(x) * 0.4342944819032518;
    }

    public static double log1p(double x) {
        double u = 1 + x;
        return u == 1 ? x : log(u) * x / (u - 1);
    }

    public static double expm1(double x) {
        if (abs(x) < 1e-5) return x + x * x / 2 + x * x * x / 6;
        return exp(x) - 1;
    }

    public static double pow(double x, double y) {
        if (y == 0) return 1;
        if (y != y || x != x) return Double.NaN;
        if (y == 1) return x;
        boolean yInt = abs(y) < 9.007199254740992E15 && y == floor(y);
        boolean yOdd = yInt && ((long) y & 1) != 0;
        if (x == 0) {
            if (y > 0) return yOdd ? x : 0;
            return yOdd && 1 / x < 0 ? Double.NEGATIVE_INFINITY : Double.POSITIVE_INFINITY;
        }
        if (bad(x) || bad(y)) {                            // infinities
            if (bad(y)) {
                double ax = abs(x);
                if (ax == 1) return Double.NaN;
                return (ax > 1) == (y > 0) ? Double.POSITIVE_INFINITY : 0;
            }
            if (x > 0) return y > 0 ? x : 0;
            return y > 0 ? (yOdd ? x : -x) : (yOdd ? -0.0 : 0);
        }
        if (yInt && abs(y) <= 64) {                        // repeated squaring
            long n = (long) abs(y);
            double r = 1, b = x;
            while (n != 0) {
                if ((n & 1) != 0) r *= b;
                b *= b;
                n >>= 1;
            }
            return y < 0 ? 1 / r : r;
        }
        if (x < 0) {
            if (!yInt) return Double.NaN;
            double r = exp(y * log(-x));
            return yOdd ? -r : r;
        }
        return exp(y * log(x));
    }

    public static double cbrt(double x) {
        if (x == 0 || bad(x)) return x;
        double a = abs(x);
        double r = exp(log(a) / 3);
        r = r - (r * r * r - a) / (3 * r * r);             // one Newton step
        return x < 0 ? -r : r;
    }

    public static double sinh(double x) {
        double e = exp(x);
        return (e - 1 / e) / 2;
    }

    public static double cosh(double x) {
        double e = exp(x);
        return (e + 1 / e) / 2;
    }

    public static double tanh(double x) {
        if (x > 20) return 1;
        if (x < -20) return -1;
        double e = exp(2 * x);
        return (e - 1) / (e + 1);
    }

    public static double rint(double x) {
        double f = floor(x), d = x - f;
        if (d > 0.5 || (d == 0.5 && f / 2 != floor(f / 2))) f += 1;
        return f;
    }

    private static java.util.Random random;

    public static double random() {
        if (random == null) random = new java.util.Random();
        return random.nextDouble();
    }
}
