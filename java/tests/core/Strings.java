// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann

/** String constants, concatenation, String/StringBuilder methods, boxing, System.out. */
public class Strings {
    static String kind(String s) {
        switch (s) {                       // hashCode + lookupswitch + equals
        case "apple": return "fruit";
        case "carrot": return "vegetable";
        default: return "unknown";
        }
    }

    public static void main(String[] args) {
        String a = "Hello";
        String b = "World";
        System.out.println(a + ", " + b + "!");
        int n = 42;
        long big = 1234567890123L;
        System.out.println("n=" + n + " big=" + big + " neg=" + (-n) + " c=" + 'x' + " t=" + true);
        System.out.println(Integer.MIN_VALUE + " " + Long.MIN_VALUE);
        System.out.println(a.length() + " " + a.charAt(1) + " " + a.indexOf('l') + " " + a.lastIndexOf("l"));
        System.out.println(a.substring(1, 4) + "|" + "  trim me ".trim() + "|" + a.toUpperCase() + a.toLowerCase());
        System.out.println(a.equals("Hel" + "lo") + " " + a.equals(b) + " " + "hello".equalsIgnoreCase(a));
        System.out.println(a.hashCode() + " " + "".hashCode() + " " + a.compareTo(b) + " " + b.compareTo(a));
        System.out.println(a.startsWith("He") + " " + a.endsWith("lo") + " " + a.contains("ell") + " " + a.indexOf("xyz"));
        System.out.println("a-b-c".replace('-', '+') + " " + "aXbXc".replace("X", "--") + " " + a.concat(b));
        System.out.println(kind("apple") + " " + kind("carrot") + " " + kind("stone"));

        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 10; i++) sb.append(i).append(',');
        sb.setLength(sb.length() - 1);
        System.out.println(sb + " " + sb.length());
        System.out.println(new StringBuilder("abcdef").reverse().insert(2, "--").deleteCharAt(0));

        System.out.println(Integer.toString(255, 16) + " " + Integer.toHexString(-1) + " "
                + Integer.toBinaryString(10) + " " + Long.toHexString(big) + " " + Long.toString(-big, 36));
        System.out.println(Integer.parseInt("-12345") + Integer.parseInt("7f", 16) + " " + Long.parseLong("-9223372036854775808"));
        try {
            Integer.parseInt("12x");
        } catch (NumberFormatException e) {
            System.out.println("caught " + e.getMessage());
        }

        Integer i1 = 100, i2 = 100, i3 = 1000;
        int sum = i1 + i2 + i3;
        System.out.println(sum + " " + (i1 == i2) + " " + i3.equals(1000) + " " + i1.compareTo(i3));
        Character ch = 'q';
        Boolean bo = Boolean.valueOf("TRUE");
        System.out.println(ch + " " + bo + " " + Character.isDigit('5') + Character.isLetter('5')
                + " " + Character.toUpperCase('z') + Character.digit('f', 16));

        char[] cs = a.toCharArray();
        cs[0] = 'J';
        System.out.println(new String(cs) + " " + String.valueOf(cs, 1, 3) + " " + a);
        byte[] utf = "grüße €".getBytes();
        System.out.println(utf.length + " " + new String(utf) + " " + "über".length());
        System.out.println(Math.max(3, 9) + " " + Math.abs(-7) + " " + Math.floorMod(-7, 3) + " " + Math.min(-2L, 5L));

        try {
            Object o = null;
            o.toString();
        } catch (NullPointerException e) {
            System.out.println("npe");     // (the JDK adds a message, the runtime does not)
        }
        try {
            throw new IllegalStateException("bad state");
        } catch (RuntimeException e) {
            System.out.println(e);
        }
        try {
            "abc".charAt(5);
        } catch (StringIndexOutOfBoundsException e) {
            System.out.println("sioobe");
        }
        int[] src = {1, 2, 3, 4, 5};
        System.arraycopy(src, 0, src, 1, 4);
        char[] cc = new char[5];
        "abcdefg".getChars(1, 6, cc, 0);
        System.out.println(src[0] + "" + src[1] + src[2] + src[3] + src[4] + " " + new String(cc));
        Object plain = new Object();
        System.out.println(plain.equals(plain) + " " + (plain.hashCode() == System.identityHashCode(plain)));
        System.out.println(String.join("/", "a", "b", "c") + " " + String.valueOf((Object) null));
    }
}
