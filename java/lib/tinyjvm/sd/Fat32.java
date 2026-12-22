// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package tinyjvm.sd;

/**
 * FAT32 on a {@link BlockDevice}: MBR partition (type 0x0B/0x0C) or a card
 * formatted without one, 512-byte sectors, long file names, case-insensitive
 * path lookup. Files are read whole or by sectors into int[] (4 bytes per
 * int, little-endian), which is also the format {@link tinyjvm.Rt#define}
 * takes. Writing: see {@link FatWriter}.
 */
public final class Fat32 {
    final BlockDevice dev;
    private final int[] sec = new int[128];
    int fatStart, dataStart, spc, rootCluster;
    int nfats, fatSize, maxCluster, fsInfo, hint = 2;
    boolean fsInfoDone;
    int fatCached = -1;
    final int[] fat = new int[128];
    private final char[] lfn = new char[260];
    // byte offsets of the 13 UTF-16 characters in a long-name entry
    private static final int[] LFN_POS = {1, 3, 5, 7, 9, 14, 16, 18, 20, 22, 24, 28, 30};

    public Fat32(BlockDevice dev) {
        this.dev = dev;
    }

    /** Reads the partition table and the boot sector; false if no FAT32 is found. */
    public boolean mount() {
        if (!dev.read(0, sec, 0) || u16(510) != 0xAA55) return false;
        int part = 0;
        if (!isFat32Boot()) {                         // MBR: first FAT32 partition
            for (int p = 446; p < 510 && part == 0; p += 16) {
                int type = u8(p + 4);
                if (type == 0x0B || type == 0x0C) part = u32(p + 8);
            }
            if (part == 0 || !dev.read(part, sec, 0) || !isFat32Boot()) return false;
        }
        if (u16(11) != 512) return false;
        spc = u8(13);
        fatStart = part + u16(14);
        dataStart = fatStart + u8(16) * u32(36);
        rootCluster = u32(44);
        nfats = u8(16);
        fatSize = u32(36);
        fsInfo = part + u16(48);
        if (spc != 0) maxCluster = (u32(32) - (dataStart - part)) / spc + 2;
        return spc != 0;
    }

    private boolean isFat32Boot() {
        return u16(510) == 0xAA55 && u16(11) == 512 && u16(22) == 0 && u32(36) != 0;
    }

    /**
     * Directory entry of path ("/classes/java/util/ArrayList.class"):
     * {first cluster, size in bytes, attributes, location}, or null if not
     * found (location: (sector << 4) | entry index in the sector).
     */
    public int[] find(String path) {
        int cluster = rootCluster;
        int[] entry = null;
        int i = 0;
        while (i < path.length()) {
            int j = path.indexOf('/', i);
            if (j < 0) j = path.length();
            if (j > i) {
                if (entry != null && (entry[2] & 0x10) == 0) return null;   // not a directory
                entry = lookup(cluster, path.substring(i, j));
                if (entry == null) return null;
                cluster = entry[0];
            }
            i = j + 1;
        }
        return entry;
    }

    /** Reads a whole file: {length, bytes packed 4 per int}, or null. */
    public int[] read(String path) {
        return read(path, null);
    }

    /**
     * Same as {@link #read(String)}, into buf if it is large enough (there is
     * no GC yet, so callers that read many files reuse one buffer).
     */
    public int[] read(String path, int[] buf) {
        int[] e = find(path);
        if (e == null || (e[2] & 0x10) != 0) return null;
        int size = e[1];
        int words = 1 + ((size + 511) >>> 9) * 128;
        int[] data = buf != null && buf.length >= words ? buf : new int[words];
        data[0] = size;
        int off = 1;
        for (int c = e[0]; off < words && c >= 2 && c < 0x0FFFFFF8; c = next(c)) {
            int lba = dataStart + (c - 2) * spc;
            for (int s = 0; s < spc && off < words; s++, off += 128) {
                if (!dev.read(lba + s, data, off)) return null;
            }
        }
        return data;
    }

    /**
     * Reads count sectors of the file with directory entry e (from
     * {@link #find}), starting at sector first of the file, into buf at
     * word off (128 words per sector); false on a read error or past the
     * end of the cluster chain. Reads that move forward through one file
     * continue the chain walk where the last one stopped.
     */
    public boolean readSectors(int[] e, int first, int count, int[] buf, int off) {
        int ci = first / spc;                             // cluster index in the file
        int c;
        if (e[0] == walkStart && ci >= walkIndex) {
            c = walkCluster;
            ci -= walkIndex;
        } else {
            c = e[0];
            walkStart = e[0];
            walkIndex = 0;
        }
        walkIndex += ci;
        for (; ci > 0 && c >= 2 && c < 0x0FFFFFF8; ci--) c = next(c);
        walkCluster = c;
        int s = first % spc;
        while (count > 0) {
            if (c < 2 || c >= 0x0FFFFFF8) return false;
            if (!dev.read(dataStart + (c - 2) * spc + s, buf, off)) return false;
            off += 128;
            count--;
            if (++s == spc && count > 0) {
                s = 0;
                c = next(c);
            }
        }
        return true;
    }

    int walkStart = -1, walkIndex, walkCluster;  // readSectors' chain position

    /** A text file as a String (bytes taken as Latin-1), or null. */
    public String readText(String path) {
        int[] d = read(path);
        if (d == null) return null;
        char[] c = new char[d[0]];
        for (int i = 0; i < c.length; i++) c[i] = (char) ((d[1 + (i >>> 2)] >>> ((i & 3) << 3)) & 0xFF);
        return new String(c);
    }

    // Directories are read once into a table {name hash, cluster, size,
    // attributes, location} per entry (the hash is case-insensitive), so later lookups
    // read no sectors: the class directories hold hundreds of entries.
    int[] dirKeys = new int[8];                       // directory start clusters
    int[][] dirTabs = new int[8][];
    int dirCount;

    // entry named name in the directory starting at cluster
    private int[] lookup(int cluster, String name) {
        int[] t = null;
        for (int i = 0; i < dirCount; i++) {
            if (dirKeys[i] == cluster) t = dirTabs[i];
        }
        if (t == null) {
            t = scan(cluster);
            if (t == null) return null;
            if (dirCount == dirKeys.length) {
                int[] k = new int[2 * dirCount];
                int[][] v = new int[2 * dirCount][];
                System.arraycopy(dirKeys, 0, k, 0, dirCount);
                System.arraycopy(dirTabs, 0, v, 0, dirCount);
                dirKeys = k;
                dirTabs = v;
            }
            dirKeys[dirCount] = cluster;
            dirTabs[dirCount++] = t;
        }
        int h = 0;
        for (int k = 0; k < name.length(); k++) h = 31 * h + upper(name.charAt(k));
        for (int i = 1; i < t[0]; i += 5) {
            if (t[i] == h) return new int[] {t[i + 1], t[i + 2], t[i + 3], t[i + 4]};
        }
        return null;
    }

    /** Names in the directory path (without "." and ".."), or null if it is not a directory. */
    public String[] list(String path) {
        int cluster = rootCluster;
        int i = 0;
        while (i < path.length() && path.charAt(i) == '/') i++;
        if (i < path.length()) {
            int[] e = find(path);
            if (e == null || (e[2] & 0x10) == 0) return null;
            cluster = e[0];
        }
        names = new String[16];
        nameCount = 0;
        int[] t = scan(cluster);
        String[] r = new String[t == null ? 0 : nameCount];
        System.arraycopy(names, 0, r, 0, r.length);
        names = null;
        return r;
    }

    private String[] names;                           // set while list() scans
    private int nameCount;

    private void addName(String s) {
        if (s.equals(".") || s.equals("..")) return;
        if (nameCount == names.length) {
            String[] g = new String[2 * nameCount];
            System.arraycopy(names, 0, g, 0, nameCount);
            names = g;
        }
        names[nameCount++] = s;
    }

    // the table of the directory starting at cluster: {used length, entries...}
    private int[] scan(int cluster) {
        int[] t = new int[1 + 5 * 32];
        int n = 1;
        int lfnLen = 0;
        for (int c = cluster; c >= 2 && c < 0x0FFFFFF8; c = next(c)) {
            int lba = dataStart + (c - 2) * spc;
            for (int s = 0; s < spc; s++) {
                if (!dev.read(lba + s, sec, 0)) return null;
                for (int o = 0; o < 512; o += 32) {
                    int first = u8(o);
                    if (first == 0) {                               // end of directory
                        t[0] = n;
                        return t;
                    }
                    int attr = u8(o + 11);
                    if (first == 0xE5) {
                        lfnLen = 0;
                    } else if (attr == 0x0F) {                       // long name part
                        int seq = first & 0x1F;
                        if ((first & 0x40) != 0) lfnLen = 0;     // last part comes first
                        int at = (seq - 1) * 13;
                        for (int k = 0; k < 13 && at + k < 260; k++) {
                            int b = o + LFN_POS[k];               // UTF-16LE, inline u16
                            int ch = ((sec[b >>> 2] >>> ((b & 3) << 3)) & 0xFF)
                                   | (((sec[(b + 1) >>> 2] >>> (((b + 1) & 3) << 3)) & 0xFF) << 8);
                            if (ch == 0 || ch == 0xFFFF) break;
                            lfn[at + k] = (char) ch;
                            if (at + k + 1 > lfnLen) lfnLen = at + k + 1;
                        }
                    } else if ((attr & 0x08) == 0) {                // file or directory
                        int h = 0;
                        if (lfnLen > 0) {
                            for (int k = 0; k < lfnLen; k++) h = 31 * h + upper(lfn[k]);
                            if (names != null) addName(new String(lfn, 0, lfnLen));
                        } else {                                     // "NAME.EXT"
                            char[] sn = names != null ? new char[12] : null;
                            int sl = 0;
                            for (int k = 0; k < 11; k++) {
                                int ch = u8(o + k);
                                if (k == 8 && ch != ' ') {
                                    h = 31 * h + '.';
                                    if (sn != null) sn[sl++] = '.';
                                }
                                if (ch != ' ') {
                                    h = 31 * h + ch;
                                    if (sn != null) sn[sl++] = (char) ch;
                                }
                            }
                            if (sn != null) addName(new String(sn, 0, sl));
                        }
                        lfnLen = 0;
                        if (n + 5 > t.length) {
                            int[] g = new int[2 * t.length];
                            System.arraycopy(t, 0, g, 0, n);
                            t = g;
                        }
                        int cl = (u16(o + 20) << 16) | u16(o + 26);
                        t[n] = h;
                        t[n + 1] = cl == 0 && (attr & 0x10) != 0 ? rootCluster : cl;  // ".." of a top directory
                        t[n + 2] = u32(o + 28);
                        t[n + 3] = attr;
                        t[n + 4] = ((lba + s) << 4) | (o >>> 5);
                        n += 5;
                    } else {
                        lfnLen = 0;
                    }
                }
            }
        }
        t[0] = n;
        return t;
    }

    FatWriter writer;                                 // FatWriter.of

    // next cluster in the FAT chain
    int next(int c) {
        int s = fatStart + (c >>> 7);
        if (s != fatCached) {
            if (fatDirty) flushFat();
            if (!dev.read(s, fat, 0)) return 0x0FFFFFFF;
            fatCached = s;
        }
        return fat[c & 127] & 0x0FFFFFFF;
    }

    boolean fatDirty;                                 // fat[] changed by FatWriter

    // writes the cached FAT sector to every FAT copy if it was changed
    boolean flushFat() {
        if (!fatDirty) return true;
        fatDirty = false;
        for (int i = 0; i < nfats; i++) {
            if (!dev.write(fatCached + i * fatSize, fat, 0)) return false;
        }
        return true;
    }

    // case folding of the name hashes: ASCII only (FAT folds more, but
    // both sides of a comparison use this)
    static int upper(int c) {
        return c >= 'a' && c <= 'z' ? c - 32 : c;
    }

    private int u8(int i) {
        return (sec[i >>> 2] >>> ((i & 3) << 3)) & 0xFF;
    }

    private int u16(int i) {
        return u8(i) | (u8(i + 1) << 8);
    }

    private int u32(int i) {
        return u16(i) | (u16(i + 2) << 16);
    }
}
