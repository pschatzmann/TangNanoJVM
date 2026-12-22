// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
import tinyjvm.Out;

/**
 * Board check of the step 5 features: virtual and interface calls, casts,
 * exceptions, switches, long arithmetic and static initialisers. The
 * output must equal `java Features` on the host (with java/host on the
 * class path).
 */
public class Features {
    static int[] squares = new int[4];

    static {
        for (int i = 0; i < squares.length; i++) squares[i] = i * i;
    }

    interface Shape {
        int area();

        default int twice() {
            return 2 * area();
        }
    }

    static class Rect implements Shape {
        int w, h;

        Rect(int w, int h) {
            this.w = w;
            this.h = h;
        }

        public int area() {
            return w * h;
        }
    }

    static class Square extends Rect {
        Square(int s) {
            super(s, s);
        }

        public int twice() {
            return -super.twice();
        }
    }

    static class Fail extends RuntimeException {
        int code;

        Fail(int code) {
            this.code = code;
        }
    }

    static int thrower(int n) {
        if (n == 0) throw new Fail(7);
        return thrower(n - 1);
    }

    static int kind(int x) {
        switch (x) {
            case 1: return 10;
            case 2: return 20;
            case 3: return 30;
            default: return -1;
        }
    }

    static int sparse(int x) {
        switch (x) {
            case -500: return 1;
            case 77: return 2;
            case 100000: return 3;
            default: return 0;
        }
    }

    public static void main(String[] args) {
        for (int v : squares) Out.println(v);
        Shape[] shapes = {new Rect(2, 3), new Square(4), new Rect(1, 5)};
        int sum = 0;
        for (Shape s : shapes) sum += s.area() + s.twice();
        Out.println(sum);
        Out.println(shapes[1] instanceof Rect ? 1 : 0);
        try {
            Square q = (Square) shapes[0];
            Out.println(q.area());
        } catch (ClassCastException e) {
            Out.println(-2);
        }
        try {
            thrower(10);
        } catch (Fail f) {
            Out.println(f.code);
        }
        int zero = 0;
        try {
            Out.println(1 / zero);
        } catch (ArithmeticException e) {
            Out.println(-3);
        } finally {
            Out.println(99);
        }
        for (int i = 0; i <= 4; i++) Out.println(kind(i) + sparse(i == 2 ? 77 : i * -250));
        long a = 123456789012L, b = -987654321L;
        Out.println(a * b);
        Out.println(a / b);
        Out.println(a % 1000);
        Out.println((a << 7) ^ (b >>> 3));
        Out.println(a > b ? 1 : 0);
    }
}
