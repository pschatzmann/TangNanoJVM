// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann

/** Enums (values, valueOf, switch, bodies) and the minimal java.lang.Class. */
public class Enums {
    enum Color { RED, GREEN, BLUE }

    enum Op {
        ADD("+") {
            int apply(int a, int b) { return a + b; }
        },
        MUL("*") {
            int apply(int a, int b) { return a * b; }
        };

        final String sym;

        Op(String sym) { this.sym = sym; }

        abstract int apply(int a, int b);
    }

    interface Shape {}

    static class Sq implements Shape {}

    static String name(Color c) {
        switch (c) {
            case RED: return "r";
            case GREEN: return "g";
            default: return "b";
        }
    }

    public static void main(String[] args) {
        for (Color c : Color.values()) System.out.print(c + ":" + c.ordinal() + name(c) + " ");
        System.out.println();
        System.out.println(Color.valueOf("BLUE") == Color.BLUE);
        System.out.println(Color.RED.compareTo(Color.BLUE) + " " + Color.GREEN.name());
        try {
            Color.valueOf("PINK");
        } catch (IllegalArgumentException e) {
            System.out.println(e.getMessage());
        }
        for (Op o : Op.values()) System.out.print(o.sym + o.apply(6, 7) + " ");
        System.out.println();
        System.out.println(Op.ADD.getDeclaringClass().getSimpleName() + " " + Op.valueOf("MUL").sym);
        System.out.println(Color.class.getName() + " " + Color.class.getSimpleName());
        System.out.println(Color.class.isEnum() + " " + Enums.class.isEnum());
        Object[] k = Color.class.getEnumConstants();
        System.out.println(k.length + " " + k[2]);
        Object s = new Sq();
        System.out.println(s.getClass().getName() + " " + (s.getClass() == Sq.class));
        System.out.println(Shape.class.isInstance(s) + " " + Shape.class.isInstance("x")
                + " " + Shape.class.isInterface() + " " + Shape.class);
        System.out.println(Sq.class.getSuperclass() + " " + Object.class.getSuperclass());
        System.out.println(new int[1].getClass().getName() + " " + int[].class.getSimpleName()
                + " " + new long[0][0].getClass().isArray());
        System.out.println("abc".getClass().getName() + " " + Integer.valueOf(3).getClass().getSimpleName());
    }
}
