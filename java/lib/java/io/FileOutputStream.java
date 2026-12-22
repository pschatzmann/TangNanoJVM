// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package java.io;

import tinyjvm.Rt;
import tinyjvm.sd.Fat32;
import tinyjvm.sd.FatWriter;
import tinyjvm.sd.Volume;

/**
 * Runtime-library version: writes a file of the SD card's FAT32 volume
 * (paths as in FileInputStream). A new file gets an 8.3 name (stored in
 * upper case); its directory must exist. Bytes are buffered a sector at a
 * time; flush and close write the sector and the directory entry.
 */
public class FileOutputStream extends OutputStream {
    private int[] entry;                 // {first cluster, size, attributes, location}
    private final int[] buf = new int[128];
    private int sector = -1;             // file sector in buf
    private boolean dirty;
    private int pos;

    public FileOutputStream(String name) throws FileNotFoundException {
        this(name, false);
    }

    public FileOutputStream(String name, boolean append) throws FileNotFoundException {
        Fat32 fs = Volume.get();
        int[] e = null;
        boolean dir = false;
        if (fs != null) {
            Rt.lock++;
            e = fs.find(name);
            if (e != null && (e[2] & 0x10) != 0) {
                dir = true;
                e = null;
            } else if (e == null) {
                e = FatWriter.of(fs).create(name);
            } else if (!append && !FatWriter.of(fs).truncate(e)) {
                e = null;
            }
            Rt.lock--;
        }
        if (e == null) throw new FileNotFoundException(name + (dir ? " (Is a directory)" : " (cannot create)"));
        entry = e;
        pos = append ? e[1] : 0;
    }

    public FileOutputStream(File file) throws FileNotFoundException {
        this(file.getPath(), false);
    }

    public FileOutputStream(File file, boolean append) throws FileNotFoundException {
        this(file.getPath(), append);
    }

    // makes file sector s the one in buf (its old contents if it has any)
    private void seek(int s) throws IOException {
        if (entry == null) throw new IOException("Stream Closed");
        writeBack();
        boolean ok = true;
        if ((s << 9) < entry[1]) {
            Rt.lock++;
            ok = Volume.get().readSectors(entry, s, 1, buf, 0);
            Rt.lock--;
        } else {
            for (int i = 0; i < 128; i++) buf[i] = 0;
        }
        if (!ok) throw new IOException("read error");
        sector = s;
    }

    private void writeBack() throws IOException {
        if (!dirty) return;
        Rt.lock++;
        boolean ok = FatWriter.of(Volume.get()).writeSector(entry, sector, buf, 0);
        Rt.lock--;
        if (!ok) throw new IOException("write error (card full?)");
        dirty = false;
    }

    public void write(int b) throws IOException {
        if (pos >>> 9 != sector) seek(pos >>> 9);
        int sh = (pos & 3) << 3;
        int i = (pos & 511) >>> 2;
        buf[i] = (buf[i] & ~(0xFF << sh)) | ((b & 0xFF) << sh);
        dirty = true;
        if (++pos > entry[1]) entry[1] = pos;
    }

    public void write(byte[] b, int off, int len) throws IOException {
        if (off < 0 || len < 0 || len > b.length - off) throw new IndexOutOfBoundsException();
        for (int end = off + len; off < end; off++) write(b[off]);
    }

    /** Writes the buffered sector and the directory entry (size). */
    public void flush() throws IOException {
        if (entry == null) return;
        writeBack();
        Rt.lock++;
        boolean ok = FatWriter.of(Volume.get()).commit(entry);
        Rt.lock--;
        if (!ok) throw new IOException("write error");
    }

    public void close() throws IOException {
        if (entry == null) return;
        flush();
        entry = null;
    }
}
