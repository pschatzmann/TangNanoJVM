// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package tinyjvm;

import java.io.InputStream;

/**
 * System.in: bytes received on the console UART (io 14/15; 512-byte FIFO in
 * hardware), and the characters typed on a USB keyboard (UTF-8) once
 * tinyjvm.Hid is started.
 */
public final class SerialIn extends InputStream {
    /** Waits for the next byte (other threads run meanwhile). Never returns -1. */
    public int read() {
        int c;
        while ((c = Io.io(Io.SERIAL_READ, 0)) < 0) {
            if (Hid.active() && (c = Hid.readByte()) >= 0) return c;
            Thread.yield();
        }
        return c;
    }

    public int available() {
        int n = Io.io(Io.SERIAL_AVAILABLE, 0);
        return Hid.active() ? n + Hid.available() : n;
    }
}
