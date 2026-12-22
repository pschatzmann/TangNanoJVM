// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
import tinyjvm.Out;

/** Static initialisers (run by tinyjvm.Rt at boot) and inherited methods. */
public class Statics {
    static int[] table = new int[5];
    static int counter = 100;

    static {
        for (int i = 0; i < table.length; i++) table[i] = i * i;
    }

    static class Base {
        static int created = 7;
        int v;

        static int twice(int x) {
            return 2 * x;
        }

        int get() {
            return v + 1;
        }
    }

    static class Derived extends Base {
        int w;

        Derived(int v) {
            this.v = v;
            w = super.get();                   // invokespecial of an inherited method
        }
    }

    public static void main(String[] args) {
        for (int i = 0; i < table.length; i++) Out.println(table[i]);
        Out.println(counter++);
        Out.println(counter);
        Out.println(Base.created);
        Out.println(Derived.twice(21));        // static method found in the superclass
        Out.println(new Derived(4).w);
    }
}
