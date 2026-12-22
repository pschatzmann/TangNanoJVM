// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package java.io;

import tinyjvm.sd.Volume;

/**
 * Runtime-library version: a path on the SD card's FAT32 volume (see
 * FileInputStream). Queries, listing and delete; no directory creation.
 */
public class File {
    public static final char separatorChar = '/';
    public static final String separator = "/";

    private final String path;

    public File(String path) {
        if (path == null) throw new NullPointerException();
        this.path = path;
    }

    public File(String parent, String child) {
        this(parent == null ? child : parent.endsWith("/") ? parent + child : parent + "/" + child);
    }

    public File(File parent, String child) {
        this(parent == null ? null : parent.getPath(), child);
    }

    public String getPath() {
        return path;
    }

    public String getName() {
        return path.substring(path.lastIndexOf('/') + 1);
    }

    private boolean isRoot() {
        for (int i = 0; i < path.length(); i++) if (path.charAt(i) != '/') return false;
        return true;
    }

    /** The path without its last name, or null if there is none ("/x" gives "/"). */
    public String getParent() {
        int i = path.lastIndexOf('/');
        if (i < 0) return null;
        if (i == 0) return path.length() > 1 ? "/" : null;
        return path.substring(0, i);
    }

    /** The names in this directory, or null if it is not a directory. */
    public String[] list() {
        return Volume.list(path);
    }

    public boolean exists() {
        return isRoot() ? Volume.get() != null : Volume.find(path) != null;
    }

    public boolean isDirectory() {
        if (isRoot()) return Volume.get() != null;
        int[] e = Volume.find(path);
        return e != null && (e[2] & 0x10) != 0;
    }

    public boolean isFile() {
        int[] e = isRoot() ? null : Volume.find(path);
        return e != null && (e[2] & 0x10) == 0;
    }

    /** Size in bytes; 0 if the file does not exist. */
    public long length() {
        int[] e = isRoot() ? null : Volume.find(path);
        return e == null || (e[2] & 0x10) != 0 ? 0 : e[1] & 0xFFFFFFFFL;
    }

    public boolean canRead() {
        return exists();
    }

    public boolean canWrite() {
        return exists();
    }

    /** Deletes a file (not a directory); false if it does not exist. */
    public boolean delete() {
        return !isRoot() && Volume.delete(path);
    }

    /** Creates an empty file (8.3 name) if there is none; true if created. */
    public boolean createNewFile() throws IOException {
        if (exists()) return false;
        new FileOutputStream(path).close();
        return true;
    }

    public String toString() {
        return path;
    }
}
