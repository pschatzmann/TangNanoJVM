package java.lang;

/**
 * Wrapper for a byte value, with parsing and conversion methods.
 */
public final class Byte extends Number implements Comparable<Byte> {
    public static final byte MIN_VALUE = -128;
    public static final byte MAX_VALUE = 127;

    private final byte value;

    public Byte(byte value) { this.value = value; }

    public static Byte valueOf(byte b) { return new Byte(b); }

    public static byte parseByte(String s) {
        int i = Integer.parseInt(s);
        if (i < MIN_VALUE || i > MAX_VALUE) throw new NumberFormatException("Value out of range. Value:\"" + s + "\"");
        return (byte) i;
    }

    public static String toString(byte b) { return String.valueOf((int) b); }

    public static int compare(byte x, byte y) { return x - y; }

    public static int toUnsignedInt(byte x) { return ((int) x) & 0xff; }

    public byte byteValue() { return value; }

    public int intValue() { return value; }

    public short shortValue() { return value; }

    public long longValue() { return value; }

    public String toString() { return String.valueOf((int) value); }

    public int hashCode() { return (int) value; }

    public boolean equals(Object o) { return o instanceof Byte && ((Byte) o).value == value; }

    public int compareTo(Byte other) { return compare(value, other.value); }

    public float floatValue() { return value; }

    public double doubleValue() { return value; }
}
