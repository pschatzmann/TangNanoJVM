// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package tinyjvm;

/** Console output: one byte to the UART (hardware native, see tools/natives.py). */
public final class Uart {
    private Uart() {}

    public static native void write(int b);
}
