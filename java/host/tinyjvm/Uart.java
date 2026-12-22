// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package tinyjvm;

/** Host JVM stand-in for the Uart native, used to produce the .expected files. */
public final class Uart {
    private Uart() {}

    public static void write(int b) {
        System.out.write(b);
        System.out.flush();
    }
}
