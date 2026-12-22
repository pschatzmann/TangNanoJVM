// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package arduino;

import tinyjvm.Io;

/**
 * The Arduino Serial API on the console UART (the USB serial port of the
 * board). The baud rate is fixed by the bitstream (115200); begin() only
 * exists for compatibility.
 */
public final class Serial {
    private Serial() {}

    private static int peeked = -1;

    public static void begin(long baud) {}

    /** Bytes received and not read yet. */
    public static int available() {
        return Io.io(Io.SERIAL_AVAILABLE, 0) + (peeked >= 0 ? 1 : 0);
    }

    /** The next byte, or -1 if none has arrived. */
    public static int read() {
        int c = peeked;
        if (c >= 0) {
            peeked = -1;
            return c;
        }
        return Io.io(Io.SERIAL_READ, 0);
    }

    /** The next byte without consuming it, or -1. */
    public static int peek() {
        if (peeked < 0) peeked = Io.io(Io.SERIAL_READ, 0);
        return peeked;
    }

    /** Reads until the terminator (not included) or until nothing arrives for timeout ms. */
    public static String readStringUntil(char terminator, long timeout) {
        StringBuilder sb = new StringBuilder();
        long t0 = Arduino.millis();
        for (;;) {
            int c = read();
            if (c < 0) {
                if (Arduino.millis() - t0 > timeout) break;
                Thread.yield();
                continue;
            }
            if (c == terminator) break;
            sb.append((char) c);
            t0 = Arduino.millis();
        }
        return sb.toString();
    }

    public static void write(int b) {
        System.out.write(b);
    }

    public static void print(String s) {
        System.out.print(s);
    }

    public static void print(int v) {
        System.out.print(v);
    }

    public static void println(String s) {
        System.out.println(s);
    }

    public static void println(int v) {
        System.out.println(v);
    }

    public static void println() {
        System.out.println();
    }

    public static void flush() {}
}
