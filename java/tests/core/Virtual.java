// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
import tinyjvm.Out;

/** Step 5 slice 4: virtual and interface calls, checkcast, instanceof. */
public class Virtual {
    interface Shape {
        int area();

        default int twiceArea() {
            return 2 * area();
        }
    }

    interface Named {
        int id();
    }

    static abstract class Base implements Shape {
        int scale = 1;

        abstract int sides();

        int describe() {
            return sides() * 100 + area();
        }
    }

    static class Rect extends Base implements Named {
        int w, h;

        Rect(int w, int h) {
            this.w = w;
            this.h = h;
        }

        public int area() {
            return w * h * scale;
        }

        int sides() {
            return 4;
        }

        public int id() {
            return 7;
        }
    }

    static class Square extends Rect {
        Square(int s) {
            super(s, s);
        }

        @Override
        int describe() {
            return -super.describe();
        }
    }

    static class Tri extends Base {
        int b, h;

        Tri(int b, int h) {
            this.b = b;
            this.h = h;
        }

        public int area() {
            return b * h / 2;
        }

        int sides() {
            return 3;
        }

        public int twiceArea() {
            return 1000 + area();
        }
    }

    public static void main(String[] args) {
        Shape[] shapes = {new Rect(2, 3), new Tri(4, 5), new Square(3), new Tri(6, 1)};
        int total = 0;
        for (int round = 0; round < 3; round++) {
            for (Shape s : shapes) total += s.area();           // polymorphic site
        }
        Out.println(total);
        for (Shape s : shapes) {
            Base b = (Base) s;
            Out.println(b.describe());
            Out.println(s.twiceArea());
            Out.println(s instanceof Named ? ((Named) s).id() : -1);
            Out.println(s instanceof Rect ? 1 : 0);
            Out.println(s instanceof Square ? 1 : 0);
        }
        Object o = shapes;
        Out.println(o instanceof Shape[] ? 1 : 0);
        Out.println(o instanceof Object ? 1 : 0);
        Shape none = null;
        Out.println(none instanceof Shape ? 1 : 0);
        Out.println((Rect) none == null ? 1 : 0);
    }
}
