// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package java.io;

import tinyjvm.Rt;
import tinyjvm.sd.Fat32;
import tinyjvm.sd.Volume;

/**
 * Runtime-library version: reads a file of the SD card's FAT32 volume. Paths
 * start at the root of the card ("/data/song.wav" and "data/song.wav" are the
 * same file); names are matched without regard to case. Read only.
 */
public class FileInputStream extends InputStream {
    private int[] entry;                 // {first cluster, size, attributes}
    private final int[] buf = new int[128];
    private int sector = -1;             // file sector in buf
    private int pos;
    private final int size;

    public FileInputStream(String name) throws FileNotFoundException {
        int[] e = Volume.find(name);
        if (e == null || (e[2] & 0x10) != 0) throw new FileNotFoundException(name + " (No such file or directory)");
        entry = e;
        size = e[1];
    }

    public FileInputStream(File file) throws FileNotFoundException {
        this(file.getPath());
    }

    private void load(int s) throws IOException {
        if (entry == null) throw new IOException("Stream Closed");
        Fat32 fs = Volume.get();
        Rt.lock++;
        boolean ok = fs.readSectors(entry, s, 1, buf, 0);
        Rt.lock--;
        if (!ok) throw new IOException("read error");
        sector = s;
    }

    public int read() throws IOException {
        if (pos >= size) return -1;
        if (pos >>> 9 != sector) load(pos >>> 9);
        int b = (buf[(pos & 511) >>> 2] >>> ((pos & 3) << 3)) & 0xFF;
        pos++;
        return b;
    }

    public int read(byte[] b, int off, int len) throws IOException {
        if (off < 0 || len < 0 || len > b.length - off) throw new IndexOutOfBoundsException();
        if (len == 0) return 0;
        if (pos >= size) return -1;
        if (len > size - pos) len = size - pos;
        int end = off + len;
        while (off < end) {
            if (pos >>> 9 != sector) load(pos >>> 9);
            int stop = off + (512 - (pos & 511));     // to the end of this sector
            if (stop > end) stop = end;
            while (off < stop) {
                b[off++] = (byte) (buf[(pos & 511) >>> 2] >>> ((pos & 3) << 3));
                pos++;
            }
        }
        return len;
    }

    public long skip(long n) {
        if (n <= 0) return 0;
        long k = size - pos;
        if (n < k) k = n;
        pos += (int) k;
        return k;
    }

    public int available() {
        return size - pos;
    }

    public void close() {
        entry = null;
    }
}
