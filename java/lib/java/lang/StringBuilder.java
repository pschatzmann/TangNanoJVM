// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package java.lang;

/** Mutable string (runtime-library version; javac 8 compiles "a" + b to it). */
public final class StringBuilder implements CharSequence {
    private char[] buf;
    private int count;

    public StringBuilder() {
        buf = new char[16];
    }

    public StringBuilder(int capacity) {
        buf = new char[capacity];
    }

    public StringBuilder(String s) {
        buf = new char[s.length() + 16];
        append(s);
    }

    public StringBuilder(CharSequence s) {
        this(s.toString());
    }

    char[] value() {
        return buf;
    }

    public int length() {
        return count;
    }

    public int capacity() {
        return buf.length;
    }

    public void ensureCapacity(int n) {
        if (n > buf.length) {
            char[] b = new char[(n > 2 * buf.length + 2 ? n : 2 * buf.length + 2)];
            System.arraycopy(buf, 0, b, 0, count);
            buf = b;
        }
    }

    public void setLength(int n) {
        if (n < 0) throw new StringIndexOutOfBoundsException(n);
        ensureCapacity(n);
        for (int i = count; i < n; i++) buf[i] = 0;
        count = n;
    }

    public char charAt(int i) {
        if (i < 0 || i >= count) throw new StringIndexOutOfBoundsException(i);
        return buf[i];
    }

    public void setCharAt(int i, char c) {
        if (i < 0 || i >= count) throw new StringIndexOutOfBoundsException(i);
        buf[i] = c;
    }

    public StringBuilder append(String s) {
        if (s == null) s = "null";
        int n = s.length();
        ensureCapacity(count + n);
        s.getChars(0, n, buf, count);
        count += n;
        return this;
    }

    public StringBuilder append(char c) {
        ensureCapacity(count + 1);
        buf[count++] = c;
        return this;
    }

    public StringBuilder append(Object o) {
        return append(String.valueOf(o));
    }

    public StringBuilder append(CharSequence s) {
        return append(String.valueOf(s));
    }

    public StringBuilder append(CharSequence s, int start, int end) {
        if (s == null) s = "null";
        ensureCapacity(count + end - start);
        for (int i = start; i < end; i++) buf[count++] = s.charAt(i);
        return this;
    }

    public StringBuilder append(StringBuilder sb) {
        return append((CharSequence) sb);
    }

    public StringBuilder append(char[] c) {
        return append(c, 0, c.length);
    }

    public StringBuilder append(char[] c, int offset, int len) {
        ensureCapacity(count + len);
        System.arraycopy(c, offset, buf, count, len);
        count += len;
        return this;
    }

    public StringBuilder append(boolean b) {
        return append(b ? "true" : "false");
    }

    public StringBuilder append(int i) {
        return append(Integer.toString(i));
    }

    public StringBuilder append(long l) {
        return append(Long.toString(l));
    }

    public StringBuilder append(float f) {
        return append(Float.toString(f));
    }

    public StringBuilder append(double d) {
        return append(Double.toString(d));
    }

    public StringBuilder insert(int at, String s) {
        if (at < 0 || at > count) throw new StringIndexOutOfBoundsException(at);
        if (s == null) s = "null";
        int n = s.length();
        ensureCapacity(count + n);
        System.arraycopy(buf, at, buf, at + n, count - at);
        s.getChars(0, n, buf, at);
        count += n;
        return this;
    }

    public StringBuilder insert(int at, char[] c, int offset, int len) {
        return insert(at, new String(c, offset, len));
    }

    public StringBuilder insert(int at, boolean b) {
        return insert(at, b ? "true" : "false");
    }

    public StringBuilder insert(int at, char c) {
        return insert(at, String.valueOf(c));
    }

    public StringBuilder insert(int at, int i) {
        return insert(at, Integer.toString(i));
    }

    public StringBuilder insert(int at, Object o) {
        return insert(at, String.valueOf(o));
    }

    public StringBuilder delete(int start, int end) {
        if (end > count) end = count;
        if (start < 0 || start > end) throw new StringIndexOutOfBoundsException(start);
        System.arraycopy(buf, end, buf, start, count - end);
        count -= end - start;
        return this;
    }

    public StringBuilder deleteCharAt(int i) {
        if (i < 0 || i >= count) throw new StringIndexOutOfBoundsException(i);
        return delete(i, i + 1);
    }

    public StringBuilder replace(int start, int end, String s) {
        delete(start, end);
        return insert(start, s);
    }

    public StringBuilder reverse() {
        for (int i = 0, j = count - 1; i < j; i++, j--) {
            char c = buf[i];
            buf[i] = buf[j];
            buf[j] = c;
        }
        return this;
    }

    public int indexOf(String s) {
        return toString().indexOf(s);
    }

    public int indexOf(String s, int from) {
        return toString().indexOf(s, from);
    }

    public void trimToSize() {
        if (count < buf.length) buf = String.copy(buf, 0, count);
    }

    public int lastIndexOf(String s) {
        return toString().lastIndexOf(s);
    }

    public String substring(int start) {
        return substring(start, count);
    }

    public String substring(int start, int end) {
        if (start < 0 || end > count || start > end) throw new StringIndexOutOfBoundsException(start);
        return new String(String.copy(buf, start, end - start), true);
    }

    public CharSequence subSequence(int start, int end) {
        return substring(start, end);
    }

    public String toString() {
        return new String(String.copy(buf, 0, count), true);
    }
}
