// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package java.io;

import tinyjvm.Uart;

/**
 * Runtime-library version: prints to the console UART (or to an
 * OutputStream, such as a FileOutputStream), chars as UTF-8, line
 * separator "\n". printf/format: tinyjvm.Format.
 */
public class PrintStream extends OutputStream {
    private final OutputStream out;      // null: the console UART
    private boolean error;

    public PrintStream() {
        out = null;
    }

    public PrintStream(OutputStream out) {
        if (out == null) throw new NullPointerException();
        this.out = out;
    }

    public PrintStream(OutputStream out, boolean autoFlush) {
        this(out);
    }

    public void write(int b) {
        if (out == null) {
            Uart.write(b & 0xFF);
            return;
        }
        try {
            out.write(b);
        } catch (IOException e) {
            error = true;
        }
    }

    public void write(byte[] b, int off, int len) {
        for (int i = 0; i < len; i++) write(b[off + i]);
    }

    public void flush() {
        if (out == null) return;
        try {
            out.flush();
        } catch (IOException e) {
            error = true;
        }
    }

    public void close() {
        if (out == null) return;
        try {
            out.close();
        } catch (IOException e) {
            error = true;
        }
    }

    public boolean checkError() {
        flush();
        return error;
    }

    public void print(char c) {
        if (c < 0x80) {
            write(c);
        } else {
            if (c < 0x800) {
                write(0xC0 | (c >>> 6));
            } else {
                write(0xE0 | (c >>> 12));
                write(0x80 | ((c >>> 6) & 0x3F));
            }
            write(0x80 | (c & 0x3F));
        }
    }

    public void print(String s) {
        if (s == null) s = "null";
        for (int i = 0, n = s.length(); i < n; i++) print(s.charAt(i));
    }

    public void print(char[] c) {
        for (int i = 0; i < c.length; i++) print(c[i]);
    }

    public void print(int i) {
        print(String.valueOf(i));
    }

    public void print(long l) {
        print(String.valueOf(l));
    }

    public void print(float f) {
        print(String.valueOf(f));
    }

    public void print(double d) {
        print(String.valueOf(d));
    }

    public void print(boolean b) {
        print(b ? "true" : "false");
    }

    public void print(Object o) {
        print(String.valueOf(o));
    }

    public void println() {
        write('\n');
    }

    public void println(String s) {
        print(s);
        println();
    }

    public void println(char c) {
        print(c);
        println();
    }

    public void println(char[] c) {
        print(c);
        println();
    }

    public void println(int i) {
        print(i);
        println();
    }

    public void println(long l) {
        print(l);
        println();
    }

    public void println(float f) {
        print(f);
        println();
    }

    public void println(double d) {
        print(d);
        println();
    }

    public void println(boolean b) {
        print(b);
        println();
    }

    public void println(Object o) {
        print(String.valueOf(o));
        println();
    }

    public PrintStream printf(String format, Object... args) {
        print(tinyjvm.Format.format(format, args));
        return this;
    }

    public PrintStream format(String format, Object... args) {
        return printf(format, args);
    }
}
