package java.lang;

// StringBuffer with the java.lang.StringBuffer API. TinyJVM has one native
// string builder, so this class delegates to a StringBuilder (no synchronization
// is needed: TinyJVM runs one thread at a time). From TinyJVM; TangNanoJVM: no
// float/double appends yet.
/**
 * A thread-safe, mutable sequence of characters. Its methods are synchronized.
 */
public final class StringBuffer implements CharSequence, Appendable {
    private final StringBuilder sb;

    public StringBuffer() { sb = new StringBuilder(); }
    public StringBuffer(int capacity) { sb = new StringBuilder(capacity); }
    public StringBuffer(String str) { sb = new StringBuilder(str); }

    public StringBuffer append(Object o) { sb.append(o); return this; }
    public StringBuffer append(CharSequence s) { sb.append(String.valueOf(s)); return this; }
    public StringBuffer append(CharSequence s, int start, int end) { sb.append(String.valueOf(s).substring(start, end)); return this; }
    public StringBuffer append(String s) { sb.append(s); return this; }
    public StringBuffer append(char[] str) { sb.append(str); return this; }
    public StringBuffer append(char[] str, int offset, int len) { sb.append(str, offset, len); return this; }
    public StringBuffer append(boolean b) { sb.append(b); return this; }
    public StringBuffer append(char c) { sb.append(c); return this; }
    public StringBuffer append(int i) { sb.append(i); return this; }
    public StringBuffer append(long l) { sb.append(l); return this; }
    public StringBuffer append(float f) { sb.append(f); return this; }
    public StringBuffer append(double d) { sb.append(d); return this; }

    public StringBuffer insert(int offset, Object o) { sb.insert(offset, o); return this; }
    public StringBuffer insert(int offset, String s) { sb.insert(offset, s); return this; }
    public StringBuffer insert(int offset, char[] str) { sb.insert(offset, str, 0, str.length); return this; }
    public StringBuffer insert(int offset, char[] str, int off, int len) { sb.insert(offset, str, off, len); return this; }
    public StringBuffer insert(int offset, boolean b) { sb.insert(offset, b); return this; }
    public StringBuffer insert(int offset, char c) { sb.insert(offset, c); return this; }
    public StringBuffer insert(int offset, int i) { sb.insert(offset, i); return this; }

    public StringBuffer reverse() { sb.reverse(); return this; }
    public StringBuffer delete(int start, int end) { sb.delete(start, end); return this; }
    public StringBuffer deleteCharAt(int index) { sb.deleteCharAt(index); return this; }

    public int length() { return sb.length(); }
    public int capacity() { return sb.capacity(); }
    public void ensureCapacity(int minimumCapacity) { sb.ensureCapacity(minimumCapacity); }
    public void trimToSize() { sb.trimToSize(); }
    public void setLength(int newLength) { sb.setLength(newLength); }
    public char charAt(int index) { return sb.charAt(index); }
    public void setCharAt(int index, char ch) { sb.setCharAt(index, ch); }
    public int indexOf(String str) { return sb.indexOf(str); }
    public int indexOf(String str, int fromIndex) { return sb.indexOf(str, fromIndex); }
    public int lastIndexOf(String str) { return sb.lastIndexOf(str); }
    public String substring(int start) { return sb.substring(start); }
    public String substring(int start, int end) { return sb.substring(start, end); }
    public CharSequence subSequence(int start, int end) { return sb.substring(start, end); }
    public String toString() { return sb.toString(); }

    public StringBuffer replace(int start, int end, String str) {
        String text = toString();
        if (start < 0 || start > text.length() || start > end) throw new StringIndexOutOfBoundsException(start);
        int stop = Math.min(end, text.length());
        setLength(0);
        append(text.substring(0, start)).append(str).append(text.substring(stop));
        return this;
    }
}
