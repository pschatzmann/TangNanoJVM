// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
import tinyjvm.Rt;
import tinyjvm.sd.Fat32;
import tinyjvm.sd.SdCard;
import tinyjvm.sd.Volume;

/**
 * Boot program for running classes from the SD card (`make JVM=1 PROG=java/boot/Boot.java`):
 * mounts the FAT32 card, reads the main class name from /BOOT.CFG (first
 * line, "com.example.Hello" or "Hello"), and runs its main. Every class
 * that is not in the boot ROM is loaded on first use from /CLASSES.PAK
 * (an index and the classes, see tools/make_boot_card.py, which builds
 * the card: `make card APP=...`), or, without it, from
 * /classes/<binary name>.class (e.g. /classes/java/util/ArrayList.class).
 */
public class Boot implements Rt.ClassSource {
    private final Fat32 fs;
    private int[] buf;            // one class-file buffer for all loads (no GC yet)
    private int[] pak;            // CLASSES.PAK directory entry, or null
    private int[] index;          // its index: {count, {hash, sector, length}...}

    private Boot(Fat32 fs) {
        this.fs = fs;
    }

    private boolean openPak() {
        int[] e = fs.find("/CLASSES.PAK");
        if (e == null || (e[2] & 0x10) != 0) return false;
        int[] first = new int[128];
        if (!fs.readSectors(e, 0, 1, first, 0)) return false;
        int n = first[0];
        int sectors = (4 + 12 * n + 511) >>> 9;
        index = sectors == 1 ? first : new int[128 * sectors];
        if (sectors > 1 && !fs.readSectors(e, 0, sectors, index, 0)) return false;
        pak = e;
        return true;
    }

    public int[] find(String name) {
        if (pak == null) {
            int[] d = fs.read("/classes/" + name + ".class", buf);
            if (d != null) buf = d;   // Rt.define is done with it before the next find
            return d;
        }
        int h = Rt.hash(name);
        int n = index[0];
        for (int i = 1; i < 1 + 3 * n; i += 3) {
            if (index[i] == h) {
                int len = index[i + 2];
                int sectors = (len + 511) >>> 9;
                int words = 1 + 128 * sectors;
                if (buf == null || buf.length < words) buf = new int[words < 4097 ? 4097 : words];
                if (!fs.readSectors(pak, index[i + 1], sectors, buf, 1)) return null;
                buf[0] = len;
                return buf;
            }
        }
        return null;
    }

    public static void main(String[] args) {
        SdCard card = new SdCard();
        if (!card.init()) {
            System.out.println("Boot: no SD card");
            return;
        }
        Fat32 fs = new Fat32(card);
        if (!fs.mount()) {
            System.out.println("Boot: no FAT32 file system");
            return;
        }
        String cfg = fs.readText("/BOOT.CFG");
        if (cfg == null) {
            System.out.println("Boot: no /BOOT.CFG");
            return;
        }
        int nl = cfg.indexOf('\n');
        String main = (nl < 0 ? cfg : cfg.substring(0, nl)).trim();
        Volume.set(fs);                              // java.io uses the same volume
        Boot boot = new Boot(fs);
        boot.openPak();
        Rt.setSource(boot);
        Rt.runMain(main);
    }
}
