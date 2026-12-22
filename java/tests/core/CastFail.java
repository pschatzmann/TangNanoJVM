// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// EXPECT_PANIC: 13
import tinyjvm.Out;

/** An uncaught ClassCastException halts with panic 13. */
public class CastFail {
    static class A {}

    static class B extends A {}

    public static void main(String[] args) {
        A a = new A();
        Out.println(1);
        B b = (B) a;
        Out.println(2);
    }
}
