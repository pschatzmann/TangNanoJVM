// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// EXPECT_PANIC: 13
import tinyjvm.Out;

/** An uncaught ArrayIndexOutOfBoundsException halts with panic 13. */
public class Bounds {
    public static void main(String[] args) {
        int[] a = new int[4];
        a[3] = 9;
        Out.println(a[3]);
        int i = -1;
        Out.println(a[i]);
    }
}
