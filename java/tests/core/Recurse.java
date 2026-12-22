// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// EXPECT_PANIC: 3
import tinyjvm.Out;

/** Unbounded recursion halts with panic 3 (stack overflow). */
public class Recurse {
    static int down(int n) {
        return down(n + 1) + 1;
    }

    public static void main(String[] args) {
        Out.println(1);
        Out.println(down(0));
    }
}
