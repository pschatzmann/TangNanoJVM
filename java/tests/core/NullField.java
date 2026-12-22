// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// EXPECT_PANIC: 13
import tinyjvm.Out;

/** An uncaught NullPointerException (field access through null) halts with panic 13. */
public class NullField {
    static class Box {
        int v;
    }

    public static void main(String[] args) {
        Box b = new Box();
        b.v = 5;
        Out.println(b.v);
        b = null;
        Out.println(b.v);
    }
}
