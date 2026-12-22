// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package java.lang;

/** Runtime-library version: the classification methods cover ASCII and Latin-1. */
public final class Character implements Comparable<Character> {
    public static final int MIN_RADIX = 2;
    public static final int MAX_RADIX = 36;
    public static final char MIN_VALUE = '\u0000';
    public static final char MAX_VALUE = '\uffff';

    private static Character[] cache;
    private final char value;

    public Character(char value) {
        this.value = value;
    }

    public static Character valueOf(char c) {
        if (c > 127) return new Character(c);
        if (cache == null) cache = new Character[128];
        Character x = cache[c];
        if (x == null) cache[c] = x = new Character(c);
        return x;
    }

    public char charValue() {
        return value;
    }

    public int hashCode() {
        return value;
    }

    public boolean equals(Object o) {
        return o instanceof Character && ((Character) o).value == value;
    }

    public int compareTo(Character o) {
        return value - o.value;
    }

    public static int compare(char a, char b) {
        return a - b;
    }

    public String toString() {
        return String.valueOf(value);
    }

    public static String toString(char c) {
        return String.valueOf(c);
    }

    public static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }

    public static boolean isLetter(char c) {
        return isLowerCase(c) || isUpperCase(c) || c == 0xAA || c == 0xBA;
    }

    public static boolean isLetterOrDigit(char c) {
        return isLetter(c) || isDigit(c);
    }

    public static boolean isAlphabetic(int c) {
        return isLetter((char) c);
    }

    public static boolean isWhitespace(char c) {
        return c == ' ' || (c >= 0x09 && c <= 0x0D) || (c >= 0x1C && c <= 0x1F);
    }

    public static boolean isSpaceChar(char c) {
        return c == ' ' || c == 0xA0;
    }

    public static boolean isUpperCase(char c) {
        return (c >= 'A' && c <= 'Z') || (c >= 0xC0 && c <= 0xDE && c != 0xD7);
    }

    public static boolean isLowerCase(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 0xDF && c <= 0xFF && c != 0xF7) || c == 0xB5
                || c == 0xAA || c == 0xBA;
    }

    public static char toUpperCase(char c) {
        if ((c >= 'a' && c <= 'z') || (c >= 0xE0 && c <= 0xFE && c != 0xF7)) return (char) (c - 32);
        if (c == 0xFF) return 0x178;
        if (c == 0xB5) return 0x39C;
        return c;
    }

    public static char toLowerCase(char c) {
        if ((c >= 'A' && c <= 'Z') || (c >= 0xC0 && c <= 0xDE && c != 0xD7)) return (char) (c + 32);
        return c;
    }

    public static int digit(char c, int radix) {
        int d = c >= '0' && c <= '9' ? c - '0'
                : c >= 'a' && c <= 'z' ? c - 'a' + 10
                : c >= 'A' && c <= 'Z' ? c - 'A' + 10 : 99;
        return d < radix ? d : -1;
    }

    public static char forDigit(int d, int radix) {
        if (d < 0 || d >= radix || radix < MIN_RADIX || radix > MAX_RADIX) return 0;
        return (char) (d < 10 ? '0' + d : 'a' - 10 + d);
    }
}
