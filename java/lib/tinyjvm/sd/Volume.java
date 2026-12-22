// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package tinyjvm.sd;

import tinyjvm.Rt;

/**
 * The FAT32 volume of the SD card, shared by the class loader (java/boot/Boot)
 * and java.io. Mounted on first use if Boot did not do it. Callers hold
 * Rt.lock around card accesses, so threads do not interleave SPI transfers.
 */
public final class Volume {
    private Volume() {}

    private static Fat32 fs;
    private static boolean tried;

    /** Boot's mounted volume. */
    public static void set(Fat32 f) {
        fs = f;
        tried = true;
    }

    /** The mounted volume, or null when there is no card or no FAT32 on it. */
    public static Fat32 get() {
        if (!tried) {
            tried = true;
            Rt.lock++;
            SdCard card = new SdCard();
            if (card.init()) {
                Fat32 f = new Fat32(card);
                if (f.mount()) fs = f;
            }
            Rt.lock--;
        }
        return fs;
    }

    /** Directory entry {first cluster, size, attributes} of path, or null; "" and "/" are the root (null too). */
    public static int[] find(String path) {
        Fat32 f = get();
        if (f == null) return null;
        Rt.lock++;
        int[] e = f.find(path);
        Rt.lock--;
        return e;
    }

    /** Names in the directory path, or null (not a directory, no card). */
    public static String[] list(String path) {
        Fat32 f = get();
        if (f == null) return null;
        Rt.lock++;
        String[] r = f.list(path);
        Rt.lock--;
        return r;
    }

    /** Deletes the file path; false if there is none (or no card). */
    public static boolean delete(String path) {
        Fat32 f = get();
        if (f == null) return false;
        Rt.lock++;
        boolean ok = FatWriter.of(f).delete(path);
        Rt.lock--;
        return ok;
    }
}
