// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package java.io;

/** Runtime-library version: a source of bytes. */
public abstract class InputStream implements Closeable {
    /** The next byte (0-255), or -1 at the end of the stream. */
    public abstract int read() throws IOException;

    public int read(byte[] b) throws IOException {
        return read(b, 0, b.length);
    }

    /** Reads up to len bytes; returns the count, or -1 at the end. Blocks only for the first byte. */
    public int read(byte[] b, int off, int len) throws IOException {
        if (off < 0 || len < 0 || len > b.length - off) throw new IndexOutOfBoundsException();
        if (len == 0) return 0;
        int c = read();
        if (c < 0) return -1;
        b[off] = (byte) c;
        int n = 1;
        while (n < len && available() > 0) {
            c = read();
            if (c < 0) break;
            b[off + n++] = (byte) c;
        }
        return n;
    }

    public long skip(long n) throws IOException {
        long k = 0;
        while (k < n && read() >= 0) k++;
        return k;
    }

    /** Bytes that can be read without blocking. */
    public int available() throws IOException {
        return 0;
    }

    public void close() throws IOException {}
}
