// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package tinyjvm.sd;

/**
 * Writing on a {@link Fat32} volume (a class of its own, so the boot ROM,
 * which only reads, does not hold it): files are created (8.3 names, upper
 * case), truncated, extended and deleted; directories are not created.
 * Both FAT copies are written (changes are collected per FAT sector); the FSInfo free-cluster hint is marked
 * unknown. Entries are {first cluster, size, attributes, location} as
 * returned by {@link Fat32#find}.
 */
public final class FatWriter {
    private final Fat32 f;

    private FatWriter(Fat32 f) {
        this.f = f;
    }

    /** The writer of volume f. */
    public static FatWriter of(Fat32 f) {
        if (f.writer == null) f.writer = new FatWriter(f);
        return f.writer;
    }

    /**
     * Creates an empty file (8.3 name; the directories must exist) and
     * returns its entry (see {@link #find}), or null if the name is not a
     * valid 8.3 name, the directory does not exist or the card is full.
     */
    public int[] create(String path) {
        int k = path.lastIndexOf('/');
        int dir = f.rootCluster;
        if (k > 0) {
            int[] d = f.find(path.substring(0, k));
            if (d == null || (d[2] & 0x10) == 0) return null;
            dir = d[0];
        }
        int[] name = shortName(path.substring(k + 1));
        if (name == null) return null;
        int[] b = new int[128];
        int last = 0;
        for (int c = dir; c >= 2 && c < 0x0FFFFFF8; c = f.next(c)) {
            last = c;
            int lba = f.dataStart + (c - 2) * f.spc;
            for (int s = 0; s < f.spc; s++) {
                if (!f.dev.read(lba + s, b, 0)) return null;
                for (int o = 0; o < 512; o += 32) {
                    int first = b[o >>> 2] & 0xFF;
                    if (first == 0 || first == 0xE5) return newEntry(dir, b, lba + s, o, name);
                }
            }
        }
        // directory full: one more cluster, zeroed
        int c = alloc(last);
        if (c == 0) return null;
        for (int i = 0; i < 128; i++) b[i] = 0;
        int lba = f.dataStart + (c - 2) * f.spc;
        for (int s = 1; s < f.spc; s++) {
            if (!f.dev.write(lba + s, b, 0)) return null;
        }
        return newEntry(dir, b, lba, 0, name);
    }

    // writes a file entry into sector buffer b at byte o and to sector lba
    private int[] newEntry(int dir, int[] b, int lba, int o, int[] name) {
        for (int i = 0; i < 32; i++) put8(b, o + i, i < 11 ? name[i] : 0);
        put8(b, o + 11, 0x20);                        // archive
        put16(b, o + 16, 0x5C21);                     // dates 2026-01-01
        put16(b, o + 18, 0x5C21);
        put16(b, o + 24, 0x5C21);
        if (!f.flushFat() || !f.dev.write(lba, b, 0)) return null;
        forget(dir);
        return new int[] {0, 0, 0x20, (lba << 4) | (o >>> 5)};
    }

    // "name.ext" as the 11 bytes of a short entry, upper case; null if not 8.3
    private static int[] shortName(String n) {
        int dot = n.lastIndexOf('.');
        int bl = dot < 0 ? n.length() : dot;
        int el = dot < 0 ? 0 : n.length() - dot - 1;
        if (bl == 0 || bl > 8 || el > 3) return null;
        int[] r = new int[11];
        for (int i = 0; i < 11; i++) r[i] = ' ';
        for (int i = 0; i < n.length(); i++) {
            if (i == dot) continue;
            int ch = Fat32.upper(n.charAt(i));
            boolean ok = ch >= 'A' && ch <= 'Z' || ch >= '0' && ch <= '9' || "$%'-_@~`!(){}^#&".indexOf(ch) >= 0;
            if (!ok) return null;
            r[i < bl ? i : 8 + i - dot - 1] = ch;
        }
        if (r[0] == 0xE5) r[0] = 0x05;
        return r;
    }

    /**
     * Writes the 128 words of buf at off as sector s of the file with entry e,
     * allocating clusters as needed (e[0] is set when the file had none).
     * Writes that move forward through one file continue the chain walk.
     * The entry on the card is updated by {@link #commit}.
     */
    public boolean writeSector(int[] e, int s, int[] buf, int off) {
        if (e[0] == 0) {
            int c = alloc(0);
            if (c == 0) return false;
            e[0] = c;
        }
        int ci = s / f.spc;
        int c;
        if (e[0] == wStart && ci >= wIndex) {
            c = wCluster;
            ci -= wIndex;
        } else {
            c = e[0];
            wStart = e[0];
            wIndex = 0;
        }
        wIndex += ci;
        for (; ci > 0; ci--) {
            int n = f.next(c);
            if (n < 2 || n >= 0x0FFFFFF8) {
                n = alloc(c);
                if (n == 0) return false;
            }
            c = n;
        }
        wCluster = c;
        return f.dev.write(f.dataStart + (c - 2) * f.spc + s % f.spc, buf, off);
    }

    private int wStart = -1, wIndex, wCluster;     // writeSector's chain position

    /** Writes the first cluster and size of e (from find or create) to its directory entry. */
    public boolean commit(int[] e) {
        if (!f.flushFat()) return false;
        int[] b = new int[128];
        int lba = e[3] >>> 4, o = (e[3] & 15) << 5;
        if (!f.dev.read(lba, b, 0)) return false;
        put16(b, o + 20, e[0] >>> 16);
        put16(b, o + 26, e[0] & 0xFFFF);
        put16(b, o + 28, e[1] & 0xFFFF);
        put16(b, o + 30, e[1] >>> 16);
        put16(b, o + 22, 0);                          // time 00:00, date 2026-01-01
        put16(b, o + 24, 0x5C21);
        if (!f.dev.write(lba, b, 0)) return false;
        for (int i = 0; i < f.dirCount; i++) {          // the cached directory tables
            int[] t = f.dirTabs[i];
            for (int j = 1; j < t[0]; j += 5) {
                if (t[j + 4] == e[3]) {
                    t[j + 1] = e[0];
                    t[j + 2] = e[1];
                }
            }
        }
        return true;
    }

    /** Frees the clusters of e and sets its size to 0 (on the card too). */
    public boolean truncate(int[] e) {
        if (!free(e[0])) return false;
        e[0] = 0;
        e[1] = 0;
        wStart = f.walkStart = -1;
        return commit(e);
    }

    /** Deletes a file (not a directory); false if it does not exist. */
    public boolean delete(String path) {
        int[] e = f.find(path);
        if (e == null || (e[2] & 0x10) != 0 || !free(e[0]) || !f.flushFat()) return false;
        int[] b = new int[128];
        int lba = e[3] >>> 4;
        if (!f.dev.read(lba, b, 0)) return false;
        int o = (e[3] & 15) << 5;
        put8(b, o, 0xE5);
        // its long-name entries just before it (in the same sector)
        for (o -= 32; o >= 0 && (b[(o + 11) >>> 2] >>> (((o + 11) & 3) << 3) & 0xFF) == 0x0F; o -= 32) {
            put8(b, o, 0xE5);
        }
        if (!f.dev.write(lba, b, 0)) return false;
        wStart = f.walkStart = -1;
        int k = path.lastIndexOf('/');
        int[] d = k > 0 ? f.find(path.substring(0, k)) : null;
        forget(d != null ? d[0] : f.rootCluster);
        return true;
    }

    // frees the cluster chain starting at c
    private boolean free(int c) {
        while (c >= 2 && c < 0x0FFFFFF8) {
            int n = f.next(c);
            if (!setFat(c, 0)) return false;
            if (c < f.hint) f.hint = c;
            c = n;
        }
        return true;
    }

    // a free cluster, marked end of chain and linked after prev (if >= 2); 0 if full
    private int alloc(int prev) {
        if (!f.fsInfoDone) {                            // free count / next free: unknown
            f.fsInfoDone = true;
            int[] b = new int[128];
            if (f.dev.read(f.fsInfo, b, 0) && b[0] == 0x41615252) {
                b[122] = -1;
                b[123] = -1;
                f.dev.write(f.fsInfo, b, 0);
            }
        }
        for (int k = 2; k < f.maxCluster; k++) {
            int c = f.hint;
            f.hint = c + 1 >= f.maxCluster ? 2 : c + 1;
            if (f.next(c) == 0) {
                if (!setFat(c, 0x0FFFFFFF)) return 0;
                if (prev >= 2 && !setFat(prev, c)) return 0;
                return c;
            }
        }
        return 0;
    }

    // FAT entry of cluster c = v (in the cached sector; every FAT copy is
    // written when another sector is needed or by the public methods)
    private boolean setFat(int c, int v) {
        int s = f.fatStart + (c >>> 7);
        if (s != f.fatCached) {
            if (!f.flushFat() || !f.dev.read(s, f.fat, 0)) return false;
            f.fatCached = s;
        }
        f.fat[c & 127] = (f.fat[c & 127] & 0xF0000000) | v;
        f.fatDirty = true;                            // written by flushFat
        return true;
    }

    // drops the cached table of the directory starting at cluster
    private void forget(int cluster) {
        for (int i = 0; i < f.dirCount; i++) {
            if (f.dirKeys[i] == cluster) {
                f.dirKeys[i] = f.dirKeys[--f.dirCount];
                f.dirTabs[i] = f.dirTabs[f.dirCount];
                f.dirTabs[f.dirCount] = null;
                return;
            }
        }
    }

    private static void put8(int[] b, int i, int v) {
        int sh = (i & 3) << 3;
        b[i >>> 2] = (b[i >>> 2] & ~(0xFF << sh)) | ((v & 0xFF) << sh);
    }

    private static void put16(int[] b, int i, int v) {
        put8(b, i, v);
        put8(b, i + 1, v >>> 8);
    }
}
