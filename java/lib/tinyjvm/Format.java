// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package tinyjvm;

/**
 * String.format and PrintStream.printf: the common part of java.util.Formatter.
 * Specifiers %[index$][flags][width][.precision]conversion with the
 * conversions d o x X s S c C b B h H f e E g G n %, the flags - 0 + space ,
 * ( #, and argument indices (n$, <). Floating-point values are rounded half-up
 * from their shortest decimal form, as the JDK does (on the board a double has
 * float precision, so fewer digits are meaningful).
 */
public final class Format {
    private Format() {}

    public static String format(String fmt, Object[] args) {
        StringBuilder out = new StringBuilder();
        int n = fmt.length(), next = 0, last = -1;
        for (int i = 0; i < n; ) {
            char ch = fmt.charAt(i++);
            if (ch != '%') {
                out.append(ch);
                continue;
            }
            int start = i - 1;
            // [index$]
            int index = -1, j = i, num = 0;
            while (j < n && fmt.charAt(j) >= '0' && fmt.charAt(j) <= '9') num = num * 10 + fmt.charAt(j++) - '0';
            if (j < n && j > i && fmt.charAt(j) == '$') {
                index = num - 1;
                i = j + 1;
            }
            // flags
            boolean left = false, zero = false, plus = false, space = false, group = false, paren = false, alt = false;
            boolean prev = false;
            for (; i < n; i++) {
                char f = fmt.charAt(i);
                if (f == '-') left = true;
                else if (f == '0') zero = true;
                else if (f == '+') plus = true;
                else if (f == ' ') space = true;
                else if (f == ',') group = true;
                else if (f == '(') paren = true;
                else if (f == '#') alt = true;
                else if (f == '<') prev = true;
                else break;
            }
            int width = -1, prec = -1;
            if (i < n && fmt.charAt(i) >= '1' && fmt.charAt(i) <= '9') {
                width = 0;
                while (i < n && fmt.charAt(i) >= '0' && fmt.charAt(i) <= '9') width = width * 10 + fmt.charAt(i++) - '0';
            }
            if (i < n && fmt.charAt(i) == '.') {
                i++;
                prec = 0;
                while (i < n && fmt.charAt(i) >= '0' && fmt.charAt(i) <= '9') prec = prec * 10 + fmt.charAt(i++) - '0';
            }
            if (i >= n) throw new IllegalArgumentException("Format specifier '" + fmt.substring(start) + "'");
            char conv = fmt.charAt(i++);
            if (conv == 'n') {
                out.append('\n');
                continue;
            }
            if (conv == '%') {
                pad(out, "%", width, left, false);
                continue;
            }
            int ai = prev ? last : index >= 0 ? index : next++;
            if (args == null || ai < 0 || ai >= args.length) {
                throw new IllegalArgumentException("Format specifier '" + fmt.substring(start, i) + "'");
            }
            last = ai;
            Object a = args[ai];
            boolean upper = conv >= 'A' && conv <= 'Z';
            String s;
            switch (Character.toLowerCase(conv)) {
                case 'b':
                    s = String.valueOf(a == null ? false : a instanceof Boolean ? ((Boolean) a).booleanValue() : true);
                    if (prec >= 0 && prec < s.length()) s = s.substring(0, prec);
                    break;
                case 'h':
                    s = a == null ? "null" : Integer.toHexString(a.hashCode());
                    break;
                case 's':
                    s = String.valueOf(a);
                    if (prec >= 0 && prec < s.length()) s = s.substring(0, prec);
                    break;
                case 'c':
                    if (a == null) s = "null";
                    else if (a instanceof Character) s = String.valueOf(((Character) a).charValue());
                    else s = String.valueOf((char) ((Number) a).intValue());
                    break;
                case 'd':
                    if (a == null) {
                        s = "null";
                        break;
                    }
                    String digits = Long.toString(abs(a));
                    if (digits.charAt(0) == '-') digits = digits.substring(1);   // Long.MIN_VALUE
                    s = sign(group(digits, group), neg(a), plus, space, paren);
                    if (zero && width > s.length()) s = zeroPad(s, width);
                    break;
                case 'x':
                case 'o': {
                    if (a == null) {
                        s = "null";
                        break;
                    }
                    long v = ((Number) a).longValue();
                    boolean wide = a instanceof Long;
                    if (!wide) v &= a instanceof Byte ? 0xFFL : a instanceof Short ? 0xFFFFL : 0xFFFFFFFFL;
                    s = unsigned(v, conv == 'o' ? 3 : 4);
                    if (alt) s = (conv == 'o' ? "0" : "0x") + s;
                    if (zero && width > s.length()) s = zeroPad(s, width);
                    break;
                }
                case 'f':
                case 'e':
                case 'g': {
                    if (a == null) {
                        s = "null";
                        break;
                    }
                    double v = ((Number) a).doubleValue();
                    if (v != v) s = "NaN";
                    else if (v - v != 0) s = sign("Infinity", v < 0, plus, space, paren);
                    else {
                        boolean negv = v < 0 || (v == 0 && 1 / v < 0);
                        String body = floating(negv ? -v : v, Character.toLowerCase(conv), prec < 0 ? 6 : prec, alt);
                        if (group && conv != 'e' && conv != 'E') {
                            int dot = body.indexOf('.');
                            if (dot < 0) dot = body.length();
                            body = group(body.substring(0, dot), true) + body.substring(dot);
                        }
                        s = sign(body, negv, plus, space, paren);
                        if (zero && width > s.length()) s = zeroPad(s, width);
                    }
                    break;
                }
                default:
                    throw new IllegalArgumentException("Conversion = '" + conv + "'");
            }
            if (upper) s = s.toUpperCase();
            pad(out, s, width, left, false);
        }
        return out.toString();
    }

    // v as an unsigned number in base 2^bits (hex: 4, octal: 3)
    private static String unsigned(long v, int bits) {
        char[] c = new char[22];
        int k = c.length;
        do {
            c[--k] = "0123456789abcdef".charAt((int) (v & ((1 << bits) - 1)));
            v >>>= bits;
        } while (v != 0);
        return new String(c, k, c.length - k);
    }

    private static boolean neg(Object a) {
        return ((Number) a).longValue() < 0;
    }

    private static long abs(Object a) {
        long v = ((Number) a).longValue();
        return v < 0 ? -v : v;         // Long.MIN_VALUE stays negative: the '-' is removed
    }

    private static String sign(String digits, boolean neg, boolean plus, boolean space, boolean paren) {
        if (neg) return paren ? "(" + digits + ")" : "-" + digits;
        if (plus) return "+" + digits;
        if (space) return " " + digits;
        return digits;
    }

    // zeros after the sign (or the opening parenthesis / 0x)
    private static String zeroPad(String s, int width) {
        int at = 0;
        while (at < s.length() && "+- (".indexOf(s.charAt(at)) >= 0) at++;
        if (s.startsWith("0x", at)) at += 2;
        StringBuilder b = new StringBuilder(s.substring(0, at));
        for (int k = s.length(); k < width; k++) b.append('0');
        return b.append(s.substring(at)).toString();
    }

    private static String group(String digits, boolean on) {
        if (!on || digits.length() <= 3) return digits;
        StringBuilder b = new StringBuilder();
        int first = digits.length() % 3;
        if (first == 0) first = 3;
        b.append(digits, 0, first);
        for (int k = first; k < digits.length(); k += 3) b.append(',').append(digits, k, k + 3);
        return b.toString();
    }

    private static void pad(StringBuilder out, String s, int width, boolean left, boolean unused) {
        if (left) out.append(s);
        for (int k = s.length(); k < width; k++) out.append(' ');
        if (!left) out.append(s);
    }

    // ---- floating point: digits d (no leading zeros) with value 0.d * 10^exp

    private static String digitsOf(double v, int[] exp) {
        String t = Double.toString(v);                 // shortest form, "1.25", "1.0E-5"
        int e = t.indexOf('E');
        int ex = 0;
        if (e >= 0) {
            ex = Integer.parseInt(t.substring(e + 1));
            t = t.substring(0, e);
        }
        int dot = t.indexOf('.');
        String d = t.substring(0, dot) + t.substring(dot + 1);
        ex += dot;
        int lead = 0;
        while (lead < d.length() - 1 && d.charAt(lead) == '0') {
            lead++;
            ex--;
        }
        d = d.substring(lead);
        int end = d.length();
        while (end > 1 && d.charAt(end - 1) == '0') end--;
        d = d.substring(0, end);
        if (d.equals("0")) ex = 1;
        exp[0] = ex;
        return d;
    }

    // keep the first n digits of d (half-up); exp[0] grows on a carry
    private static String roundDigits(String d, int n, int[] exp) {
        if (n < 0) return "0";
        if (n >= d.length()) return d;
        char[] c = d.substring(0, n).toCharArray();
        if (d.charAt(n) >= '5') {
            int k = n - 1;
            while (k >= 0 && c[k] == '9') c[k--] = '0';
            if (k >= 0) c[k]++;
            else {
                exp[0]++;
                return "1" + new String(c);
            }
        }
        return n == 0 ? "0" : new String(c);
    }

    private static String floating(double v, char conv, int prec, boolean alt) {
        int[] exp = new int[1];
        String d = digitsOf(v, exp);
        boolean isZero = d.equals("0");
        if (conv == 'g') {
            if (prec == 0) prec = 1;
            int[] e2 = {exp[0]};
            String r = isZero ? "0" : roundDigits(d, prec, e2);
            int x = isZero ? 0 : e2[0] - 1;                // decimal exponent after rounding
            if (!isZero && (x < -4 || x >= prec)) return expForm(d, exp, prec - 1);
            return fixed(d, exp, isZero, prec - (x + 1), alt);
        }
        if (conv == 'e') return expForm(isZero ? "0" : d, exp, prec);
        return fixed(d, exp, isZero, prec, alt);
    }

    private static String fixed(String d, int[] exp, boolean isZero, int prec, boolean alt) {
        StringBuilder b = new StringBuilder();
        if (isZero) {
            b.append('0');
            if (prec > 0 || alt) b.append('.');
            for (int k = 0; k < prec; k++) b.append('0');
            return b.toString();
        }
        int[] e = {exp[0]};
        String r = roundDigits(d, e[0] + prec, e);
        int ex = e[0];
        if (r.equals("0") || e[0] + prec <= 0 && r.equals("0")) ex = 1;
        // integer part
        if (ex <= 0) b.append('0');
        else for (int k = 0; k < ex; k++) b.append(k < r.length() ? r.charAt(k) : '0');
        if (prec > 0 || alt) b.append('.');
        for (int k = 0; k < prec; k++) {
            int idx = ex + k;
            b.append(idx >= 0 && idx < r.length() ? r.charAt(idx) : '0');
        }
        return b.toString();
    }

    private static String expForm(String d, int[] exp, int prec) {
        boolean isZero = d.equals("0");
        int[] e = {exp[0]};
        String r = isZero ? "0" : roundDigits(d, prec + 1, e);
        StringBuilder b = new StringBuilder();
        b.append(r.charAt(0));
        if (prec > 0) b.append('.');
        for (int k = 1; k <= prec; k++) b.append(k < r.length() ? r.charAt(k) : '0');
        int x = isZero ? 0 : e[0] - 1;
        b.append(x < 0 ? "e-" : "e+");
        int ax = x < 0 ? -x : x;
        if (ax < 10) b.append('0');
        b.append(ax);
        return b.toString();
    }
}
