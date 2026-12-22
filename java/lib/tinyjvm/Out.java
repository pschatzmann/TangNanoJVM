// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package tinyjvm;

/**
 * Minimal console printing on top of {@link Uart} (test helper until the
 * String runtime exists).
 */
public final class Out {
    private Out() {}

    public static void print(int v) {
        if (v < 0) {
            Uart.write('-');
            digits(v);
        } else {
            digits(-v);
        }
    }

    // n <= 0 (negative digits avoid the overflow of -Integer.MIN_VALUE)
    private static void digits(int n) {
        if (n <= -10) digits(n / 10);
        Uart.write('0' - n % 10);
    }

    public static void print(long v) {
        if (v < 0) {
            Uart.write('-');
            digits(v);
        } else {
            digits(-v);
        }
    }

    private static void digits(long n) {
        if (n <= -10) digits(n / 10);
        Uart.write('0' - (int) (n % 10));
    }

    public static void println(long v) {
        print(v);
        Uart.write('\n');
    }

    public static void println(int v) {
        print(v);
        Uart.write('\n');
    }

    public static void printChar(int c) {
        Uart.write(c);
    }

    public static void println() {
        Uart.write('\n');
    }
}
