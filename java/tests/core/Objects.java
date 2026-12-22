// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
import tinyjvm.Out;

/** Step 5 slice 3: objects, constructors, fields, inheritance of fields, statics. */
public class Objects {
    static class Point {
        int x, y;

        Point(int x, int y) {
            this.x = x;
            this.y = y;
        }
    }

    static class Point3 extends Point {
        int z;

        Point3(int x, int y, int z) {
            super(x, y);
            this.z = z;
        }
    }

    static class Node {
        int val;
        Node next;
    }

    static class Wide {
        byte b;
        long l;
        char c;
        double d;
        boolean f;
        short s;
    }

    static class Config {
        static int value;
        static long big;
    }

    static int counter;
    static Node head;

    static int dist(Point p) {
        return p.x * p.x + p.y * p.y;
    }

    static void push(int v) {
        Node n = new Node();
        n.val = v;
        n.next = head;
        head = n;
        counter++;
    }

    public static void main(String[] args) {
        Point p = new Point(3, 4);
        Out.println(dist(p));
        Point3 q = new Point3(1, 2, 3);
        Out.println(q.x + q.y * 10 + q.z * 100);
        Point r = q;
        r.x = 7;
        Out.println(q.x);
        Out.println(dist(q));

        for (int i = 1; i <= 10; i++) push(i * i);
        Out.println(counter);
        int s = 0;
        for (Node n = head; n != null; n = n.next) s += n.val;
        Out.println(s);
        Out.println(head.next.val);

        Wide w = new Wide();
        Out.println(w.b + w.c + (int) w.l + w.s + (w.f ? 1 : 0));
        w.b = (byte) 200;
        w.l = 0x7FFFFFFFFL;
        w.c = 'Q';
        w.d = 2.0;
        w.f = true;
        w.s = -9;
        Out.println(w.b);
        Out.println((int) w.l);
        Out.println(w.c);
        Out.println(w.f ? 1 : 0);
        Out.println(w.s);

        Config.value = 41;
        Config.value++;
        Config.big = -3L;
        Out.println(Config.value);
        Out.println((int) Config.big);

        Point[] pts = new Point[5];
        for (int i = 0; i < pts.length; i++) pts[i] = new Point(i, -i);
        int t = 0;
        for (int i = 0; i < pts.length; i++) t += dist(pts[i]);
        Out.println(t);
        Out.println(pts[4].y);
    }
}
