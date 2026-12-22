// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package tinyjvm;

/**
 * Decimal text of floats, in int arithmetic only (float values arrive and
 * leave as their IEEE bits): {@link #toString(int)} gives what
 * Float.toString gives since JDK 19 (the shortest decimal that rounds back
 * to the float, closest to its exact value), and {@link #parse(String)}
 * rounds a decimal correctly to the nearest float.
 *
 * Exact values are compared as decimal digit strings: k * 2^e is expanded
 * exactly with a small bignum (base 10000 limbs), so no rounding happens
 * anywhere. A float has at most 112 significant decimal digits.
 */
public final class FloatText {
    private FloatText() {}

    private static final int LIMBS = 40;            // 160 decimal digits

    // ---------------------------------------------------------------- exact decimals

    // The digits of k * 2^e (k > 0) into dig (most significant first, no
    // leading zeros); returns {count, decimal exponent p}: value = 0.ddd * 10^p.
    private static int expand(int k, int e, int[] dig, int[] out) {
        int[] l = new int[LIMBS];                    // little-endian, base 10000
        l[0] = k % 10000;
        l[1] = (k / 10000) % 10000;
        l[2] = k / 100000000;
        int n = 3;
        int shift = 0;
        if (e >= 0) {
            for (int i = e; i > 0; ) {
                int s = i >= 13 ? 13 : i;
                n = mul(l, n, 1 << s);
                i -= s;
            }
        } else {
            for (int i = -e; i > 0; ) {                  // k * 2^e = k * 5^-e * 10^e
                int s = i >= 4 ? 4 : i;
                n = mul(l, n, s == 4 ? 625 : s == 3 ? 125 : s == 2 ? 25 : 5);
                i -= s;
            }
            shift = e;
        }
        while (n > 1 && l[n - 1] == 0) n--;
        int c = 0;
        for (int i = n - 1; i >= 0; i--) {
            int v = l[i];
            int d3 = v / 1000, d2 = v / 100 % 10, d1 = v / 10 % 10, d0 = v % 10;
            if (c > 0 || d3 != 0) dig[c++] = d3;
            if (c > 0 || d2 != 0) dig[c++] = d2;
            if (c > 0 || d1 != 0) dig[c++] = d1;
            if (c > 0 || d0 != 0) dig[c++] = d0;
        }
        out[0] = c;
        out[1] = c + shift;
        return c;
    }

    private static int mul(int[] l, int n, int f) {
        int carry = 0;
        for (int i = 0; i < n; i++) {
            int v = l[i] * f + carry;
            l[i] = v % 10000;
            carry = v / 10000;
        }
        while (carry != 0) {
            l[n++] = carry % 10000;
            carry /= 10000;
        }
        return n;
    }

    // compares 0.a * 10^pa with 0.b * 10^pb (na, nb digits, no leading zeros; 0 digits = zero)
    private static int cmp(int[] a, int na, int pa, int[] b, int nb, int pb) {
        if (na == 0 || nb == 0) return na == 0 ? (nb == 0 ? 0 : -1) : 1;
        if (pa != pb) return pa < pb ? -1 : 1;
        for (int i = 0; i < na || i < nb; i++) {
            int x = i < na ? a[i] : 0, y = i < nb ? b[i] : 0;
            if (x != y) return x < y ? -1 : 1;
        }
        return 0;
    }

    // ---------------------------------------------------------------- float -> text

    /** Float.toString of the float with these bits. */
    public static String toString(int bits) {
        int e = (bits >>> 23) & 0xFF;
        int f = bits & 0x7FFFFF;
        String sign = bits < 0 ? "-" : "";
        if (e == 255) return f != 0 ? "NaN" : sign + "Infinity";
        if (e == 0 && f == 0) return sign + "0.0";
        int m = e == 0 ? f : f | 0x800000;
        int e2 = (e == 0 ? -149 : e - 150) - 2;          // in units of 2^e2: v = 4m
        int[] v = new int[160], lo = new int[160], hi = new int[160], c = new int[160];
        int[] o = new int[2];
        expand(4 * m, e2, v, o);
        int nv = o[0], pv = o[1];
        expand(f == 0 && e > 1 ? 4 * m - 1 : 4 * m - 2, e2, lo, o);
        int nl = o[0], pl = o[1];
        expand(4 * m + 2, e2, hi, o);
        int nh = o[0], ph = o[1];
        boolean even = (m & 1) == 0;                     // the interval ends round to x
        for (int n = 2; ; n++) {
            // v rounded to n digits, half to even
            int pc = pv;
            for (int i = 0; i < n; i++) c[i] = i < nv ? v[i] : 0;
            boolean up = false;
            if (n < nv) {
                int d = v[n];
                boolean rest = false;
                for (int i = n + 1; i < nv && !rest; i++) rest = v[i] != 0;
                up = d > 5 || (d == 5 && (rest || (c[n - 1] & 1) != 0));
            }
            if (up) {
                int i = n - 1;
                while (i >= 0 && c[i] == 9) c[i--] = 0;
                if (i < 0) {                             // 99..9 -> 10..0
                    c[0] = 1;
                    pc++;
                } else c[i]++;
            }
            int a = cmp(c, n, pc, lo, nl, pl), b = cmp(c, n, pc, hi, nh, ph);
            if ((a > 0 || (even && a == 0)) && (b < 0 || (even && b == 0))) {
                int k = n;
                while (k > 1 && c[k - 1] == 0) k--;
                return sign + format(c, k, pc - 1);
            }
        }
    }

    // digits d[0..k) with value d0.d1d2... * 10^x, in the Float.toString layout
    private static String format(int[] d, int k, int x) {
        StringBuilder sb = new StringBuilder();
        if (x >= -3 && x < 7) {
            if (x >= 0) {
                for (int i = 0; i <= x; i++) sb.append((char) ('0' + (i < k ? d[i] : 0)));
                sb.append('.');
                if (k <= x + 1) sb.append('0');
                for (int i = x + 1; i < k; i++) sb.append((char) ('0' + d[i]));
            } else {
                sb.append("0.");
                for (int i = -1; i > x; i--) sb.append('0');
                for (int i = 0; i < k; i++) sb.append((char) ('0' + d[i]));
            }
        } else {
            sb.append((char) ('0' + d[0])).append('.');
            if (k == 1) sb.append('0');
            for (int i = 1; i < k; i++) sb.append((char) ('0' + d[i]));
            sb.append('E').append(x);
        }
        return sb.toString();
    }

    // ---------------------------------------------------------------- text -> float

    /**
     * The bits of the float nearest to the decimal s (Float.parseFloat
     * syntax without hexadecimal: sign, digits, '.', exponent, f/F/d/D
     * suffix, "NaN", "Infinity"); throws NumberFormatException.
     */
    public static int parse(String s) {
        String t = s.trim();
        int i = 0, n = t.length();
        int sign = 0;
        if (i < n && (t.charAt(i) == '+' || t.charAt(i) == '-')) {
            if (t.charAt(i) == '-') sign = 0x80000000;
            i++;
        }
        if (t.startsWith("NaN", i) && i + 3 == n) return 0x7fc00000;
        if (t.startsWith("Infinity", i) && i + 8 == n) return sign | 0x7f800000;
        if (n > i && "fFdD".indexOf(t.charAt(n - 1)) >= 0) n--;
        int[] dig = new int[160];
        int nd = 0, p = 0;
        boolean any = false, dot = false;
        for (; i < n; i++) {
            char ch = t.charAt(i);
            if (ch >= '0' && ch <= '9') {
                any = true;
                if (nd == 0 && ch == '0') {               // leading zero
                    if (dot) p--;
                } else {
                    if (nd < 160) dig[nd++] = ch - '0';
                    else if (ch != '0') dig[159] = dig[159] | 1;   // sticky (beyond any tie)
                    if (!dot) p++;
                }
            } else if (ch == '.' && !dot) {
                dot = true;
            } else break;
        }
        if (!any) throw new NumberFormatException("For input string: \"" + s + "\"");
        if (i < n) {
            char ch = t.charAt(i);
            if (ch != 'e' && ch != 'E' || ++i >= n) throw new NumberFormatException("For input string: \"" + s + "\"");
            boolean neg = false;
            if (t.charAt(i) == '+' || t.charAt(i) == '-') neg = t.charAt(i++) == '-';
            int x = 0;
            if (i >= n) throw new NumberFormatException("For input string: \"" + s + "\"");
            for (; i < n; i++) {
                ch = t.charAt(i);
                if (ch < '0' || ch > '9') throw new NumberFormatException("For input string: \"" + s + "\"");
                if (x < 100000) x = x * 10 + (ch - '0');
            }
            p += neg ? -x : x;
        }
        while (nd > 0 && dig[nd - 1] == 0) nd--;
        if (nd == 0 || p < -46) return sign;
        if (p > 39) return sign | 0x7f800000;
        // largest finite float <= the value, by binary search over the bits
        int[] ex = new int[160];
        int[] o = new int[2];
        int lo = 0, hi = 0x7f7fffff;
        while (lo < hi) {
            int mid = (lo + hi + 1) >>> 1;
            if (cmpBits(dig, nd, p, mid, ex, o, 0) >= 0) lo = mid;
            else hi = mid - 1;
        }
        // round: compare with the midpoint to the next float
        int c = cmpBits(dig, nd, p, lo, ex, o, 2);
        if (c > 0 || (c == 0 && (lo & 1) != 0)) lo++;   // lo + 1 may be infinity
        return sign | lo;
    }

    // compares the decimal with the float with bits b (half = 0) or with
    // the midpoint between it and the next float (half = 2)
    private static int cmpBits(int[] dig, int nd, int p, int b, int[] ex, int[] o, int half) {
        int e = (b >>> 23) & 0xFF;
        int f = b & 0x7FFFFF;
        int m = e == 0 ? f : f | 0x800000;
        int k = 4 * m + half;
        if (k == 0) return 1;                            // nd > 0
        expand(k, (e == 0 ? -149 : e - 150) - 2, ex, o);
        return cmp(dig, nd, p, ex, o[0], o[1]);
    }
}
