package java.lang;

/**
 * Wrapper for a short value, with parsing and conversion methods.
 */
public final class Short extends Number implements Comparable<Short> {
    public static final short MIN_VALUE = -32768;
    public static final short MAX_VALUE = 32767;

    private final short value;

    public Short(short value) { this.value = value; }

    public static Short valueOf(short s) { return new Short(s); }

    public static short parseShort(String s) {
        int i = Integer.parseInt(s);
        if (i < MIN_VALUE || i > MAX_VALUE) throw new NumberFormatException("Value out of range. Value:\"" + s + "\"");
        return (short) i;
    }

    public static String toString(short s) { return String.valueOf((int) s); }

    public static int compare(short x, short y) { return x - y; }

    public short shortValue() { return value; }

    public int intValue() { return value; }

    public long longValue() { return value; }

    public String toString() { return String.valueOf((int) value); }

    public int hashCode() { return (int) value; }

    public boolean equals(Object o) { return o instanceof Short && ((Short) o).value == value; }

    public int compareTo(Short other) { return compare(value, other.value); }

    public float floatValue() { return value; }

    public double doubleValue() { return value; }
}
