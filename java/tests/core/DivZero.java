// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// EXPECT_PANIC: 13
import tinyjvm.Out;

/** An uncaught ArithmeticException (division by zero) halts with panic 13. */
public class DivZero {
    public static void main(String[] args) {
        int z = 0;
        Out.println(1);
        Out.println(5 / z);
        Out.println(2);
    }
}
