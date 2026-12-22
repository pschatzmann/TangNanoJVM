// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package java.lang;

/**
 * Immutable UTF-16 string (runtime-library version). String constants
 * (ldc) are created by tinyjvm.Rt.resolve, one object per constant-pool
 * entry; there is no intern table, so equal literals of different classes
 * are different objects. Case mapping covers ASCII and Latin-1;
 * getBytes and String(byte[]) use UTF-8. No regex methods (split,
 * matches, replaceAll) and no format yet.
 */
public final class String implements CharSequence, Comparable<String> {
    private final char[] value;
    private int hash;

    public String() {
        value = new char[0];
    }

    public String(char[] v) {
        this(v, 0, v.length);
    }

    public String(char[] v, int offset, int count) {
        check(offset, count, v.length);
        value = new char[count];
        System.arraycopy(v, offset, value, 0, count);
    }

    public String(String s) {
        value = s.value;
        hash = s.hash;
    }

    public String(StringBuilder sb) {
        this(sb.value(), 0, sb.length());
    }

    /** Decodes UTF-8. */
    public String(byte[] b) {
        this(b, 0, b.length);
    }

    /** Decodes UTF-8 (invalid sequences are taken byte by byte). */
    public String(byte[] b, int offset, int length) {
        check(offset, length, b.length);
        char[] c = new char[length];
        int n = 0;
        int end = offset + length;
        for (int i = offset; i < end; ) {
            int x = b[i++] & 0xFF;
            if (x >= 0xE0 && i + 1 < end) {
                x = ((x & 0x0F) << 12) | ((b[i] & 0x3F) << 6) | (b[i + 1] & 0x3F);
                i += 2;
            } else if (x >= 0xC0 && i < end) {
                x = ((x & 0x1F) << 6) | (b[i++] & 0x3F);
            }
            c[n++] = (char) x;
        }
        value = n == length ? c : copy(c, 0, n);
    }

    // takes v without copying (package use: StringBuilder, Integer, ...)
    String(char[] v, boolean share) {
        value = v;
    }

    private static void check(int offset, int count, int length) {
        if (offset < 0 || count < 0 || offset > length - count) {
            throw new StringIndexOutOfBoundsException(offset);
        }
    }

    static char[] copy(char[] v, int from, int n) {
        char[] c = new char[n];
        System.arraycopy(v, from, c, 0, n);
        return c;
    }

    public int length() {
        return value.length;
    }

    public boolean isEmpty() {
        return value.length == 0;
    }

    public char charAt(int i) {
        if (i < 0 || i >= value.length) throw new StringIndexOutOfBoundsException(i);
        return value[i];
    }

    public void getChars(int begin, int end, char[] dst, int dstBegin) {
        check(begin, end - begin, value.length);
        System.arraycopy(value, begin, dst, dstBegin, end - begin);
    }

    public char[] toCharArray() {
        return copy(value, 0, value.length);
    }

    /** UTF-8 bytes. */
    public byte[] getBytes() {
        int n = 0;
        for (int i = 0; i < value.length; i++) {
            char c = value[i];
            n += c < 0x80 ? 1 : c < 0x800 ? 2 : 3;
        }
        byte[] b = new byte[n];
        n = 0;
        for (int i = 0; i < value.length; i++) {
            char c = value[i];
            if (c < 0x80) {
                b[n++] = (byte) c;
            } else {
                if (c < 0x800) {
                    b[n++] = (byte) (0xC0 | (c >> 6));
                } else {
                    b[n++] = (byte) (0xE0 | (c >> 12));
                    b[n++] = (byte) (0x80 | ((c >> 6) & 0x3F));
                }
                b[n++] = (byte) (0x80 | (c & 0x3F));
            }
        }
        return b;
    }

    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof String)) return false;
        char[] w = ((String) o).value;
        if (w.length != value.length) return false;
        for (int i = 0; i < w.length; i++) {
            if (w[i] != value[i]) return false;
        }
        return true;
    }

    public boolean equalsIgnoreCase(String s) {
        return s != null && s.value.length == value.length && regionMatches(true, 0, s, 0, value.length);
    }

    public boolean contentEquals(CharSequence cs) {
        if (cs.length() != value.length) return false;
        for (int i = 0; i < value.length; i++) {
            if (cs.charAt(i) != value[i]) return false;
        }
        return true;
    }

    public boolean regionMatches(boolean ignoreCase, int off, String other, int ooff, int len) {
        if (off < 0 || ooff < 0 || off > value.length - len || ooff > other.value.length - len) {
            return false;
        }
        for (int i = 0; i < len; i++) {
            char a = value[off + i], b = other.value[ooff + i];
            if (a != b && (!ignoreCase || Character.toUpperCase(a) != Character.toUpperCase(b))) {
                return false;
            }
        }
        return true;
    }

    public boolean regionMatches(int off, String other, int ooff, int len) {
        return regionMatches(false, off, other, ooff, len);
    }

    public int hashCode() {
        int h = hash;
        if (h == 0) {
            for (int i = 0; i < value.length; i++) h = 31 * h + value[i];
            hash = h;
        }
        return h;
    }

    public int compareTo(String s) {
        int n = (value.length < s.value.length ? value.length : s.value.length);
        for (int i = 0; i < n; i++) {
            int d = value[i] - s.value[i];
            if (d != 0) return d;
        }
        return value.length - s.value.length;
    }

    public int compareToIgnoreCase(String s) {
        int n = (value.length < s.value.length ? value.length : s.value.length);
        for (int i = 0; i < n; i++) {
            int d = Character.toLowerCase(Character.toUpperCase(value[i]))
                    - Character.toLowerCase(Character.toUpperCase(s.value[i]));
            if (d != 0) return d;
        }
        return value.length - s.value.length;
    }

    public boolean startsWith(String p, int off) {
        return regionMatches(false, off, p, 0, p.value.length);
    }

    public boolean startsWith(String p) {
        return startsWith(p, 0);
    }

    public boolean endsWith(String s) {
        return startsWith(s, value.length - s.value.length);
    }

    public int indexOf(int c) {
        return indexOf(c, 0);
    }

    public int indexOf(int c, int from) {
        for (int i = (from > 0 ? from : 0); i < value.length; i++) {
            if (value[i] == c) return i;
        }
        return -1;
    }

    public int lastIndexOf(int c) {
        return lastIndexOf(c, value.length - 1);
    }

    public int lastIndexOf(int c, int from) {
        for (int i = (from < value.length - 1 ? from : value.length - 1); i >= 0; i--) {
            if (value[i] == c) return i;
        }
        return -1;
    }

    public int indexOf(String s) {
        return indexOf(s, 0);
    }

    public int indexOf(String s, int from) {
        for (int i = (from > 0 ? from : 0); i <= value.length - s.value.length; i++) {
            if (startsWith(s, i)) return i;
        }
        return -1;
    }

    public int lastIndexOf(String s) {
        return lastIndexOf(s, value.length);
    }

    public int lastIndexOf(String s, int from) {
        for (int i = (from < value.length - s.value.length ? from : value.length - s.value.length); i >= 0; i--) {
            if (startsWith(s, i)) return i;
        }
        return -1;
    }

    public boolean contains(CharSequence s) {
        return indexOf(s.toString()) >= 0;
    }

    public String substring(int begin) {
        return substring(begin, value.length);
    }

    public String substring(int begin, int end) {
        if (begin < 0 || end > value.length || begin > end) {
            throw new StringIndexOutOfBoundsException(begin < 0 ? begin : end);
        }
        if (begin == 0 && end == value.length) return this;
        return new String(copy(value, begin, end - begin), true);
    }

    public CharSequence subSequence(int begin, int end) {
        return substring(begin, end);
    }

    public String concat(String s) {
        if (s.value.length == 0) return this;
        char[] c = new char[value.length + s.value.length];
        System.arraycopy(value, 0, c, 0, value.length);
        System.arraycopy(s.value, 0, c, value.length, s.value.length);
        return new String(c, true);
    }

    public String replace(char from, char to) {
        if (from == to || indexOf(from) < 0) return this;
        char[] c = toCharArray();
        for (int i = 0; i < c.length; i++) {
            if (c[i] == from) c[i] = to;
        }
        return new String(c, true);
    }

    public String replace(CharSequence target, CharSequence replacement) {
        String t = target.toString();
        String r = replacement.toString();
        if (t.value.length == 0) {                    // r around every char
            StringBuilder sb = new StringBuilder(r);
            for (int i = 0; i < value.length; i++) sb.append(value[i]).append(r);
            return sb.toString();
        }
        int i = indexOf(t);
        if (i < 0) return this;
        StringBuilder sb = new StringBuilder();
        int last = 0;
        while (i >= 0) {
            sb.append(this, last, i).append(r);
            last = i + t.value.length;
            i = indexOf(t, last);
        }
        return sb.append(this, last, value.length).toString();
    }

    public String trim() {
        int b = 0, e = value.length;
        while (b < e && value[b] <= ' ') b++;
        while (e > b && value[e - 1] <= ' ') e--;
        return substring(b, e);
    }

    public String toLowerCase() {
        char[] c = toCharArray();
        for (int i = 0; i < c.length; i++) c[i] = Character.toLowerCase(c[i]);
        return new String(c, true);
    }

    public String toUpperCase() {
        char[] c = toCharArray();
        for (int i = 0; i < c.length; i++) c[i] = Character.toUpperCase(c[i]);
        return new String(c, true);
    }

    public String toString() {
        return this;
    }

    public String intern() {
        return this;
    }

    public static String valueOf(Object o) {
        return o == null ? "null" : o.toString();
    }

    public static String valueOf(char[] c) {
        return new String(c);
    }

    public static String valueOf(char[] c, int offset, int count) {
        return new String(c, offset, count);
    }

    public static String valueOf(boolean b) {
        return b ? "true" : "false";
    }

    public static String valueOf(char c) {
        return new String(new char[] {c}, true);
    }

    public static String valueOf(int i) {
        return Integer.toString(i);
    }

    public static String valueOf(long l) {
        return Long.toString(l);
    }

    public static String valueOf(float f) {
        return Float.toString(f);
    }

    public static String valueOf(double d) {
        return Double.toString(d);
    }

    /** As java.util.Formatter (the common subset, see tinyjvm.Format). */
    public static String format(String format, Object... args) {
        return tinyjvm.Format.format(format, args);
    }

    public static String join(CharSequence sep, CharSequence... parts) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) sb.append(sep);
            sb.append(parts[i]);
        }
        return sb.toString();
    }
}
