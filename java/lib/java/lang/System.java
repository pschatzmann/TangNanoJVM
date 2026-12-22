// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package java.lang;

import java.io.InputStream;
import java.io.PrintStream;
import tinyjvm.Rt;
import tinyjvm.SerialIn;

/** Runtime-library version: out and err both go to the console UART, in comes from it. */
public final class System {
    private System() {}

    public static final PrintStream out = new PrintStream();
    public static final PrintStream err = out;
    public static final InputStream in = new SerialIn();

    public static void arraycopy(Object src, int srcPos, Object dst, int dstPos, int length) {
        Rt.arraycopy(src, srcPos, dst, dstPos, length);
    }

    /** Runs the garbage collector (tinyjvm.Rt.gc). */
    public static void gc() {
        Rt.gc();
    }

    public static int identityHashCode(Object o) {
        return Rt.addr(o) >>> 3;
    }

    public static String lineSeparator() {
        return "\n";
    }

    private static int lastMicros, highMicros;

    // microseconds since start: the 32-bit hardware counter, extended (call
    // it at least every 71 minutes)
    private static long micros() {
        Rt.lock++;                                   // no thread switch in between
        int now = tinyjvm.Io.io(tinyjvm.Io.MICROS, 0);
        if ((now ^ 0x80000000) < (lastMicros ^ 0x80000000)) highMicros++;   // wrapped
        lastMicros = now;
        long us = ((long) highMicros << 32) | (now & 0xFFFFFFFFL);
        Rt.lock--;
        return us;
    }

    /** Milliseconds since start (there is no real-time clock). */
    public static long currentTimeMillis() {
        return micros() / 1000;
    }

    /** Nanoseconds since start, in steps of 1000. */
    public static long nanoTime() {
        return micros() * 1000;
    }
}
