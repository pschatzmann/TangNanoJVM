// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package tinyjvm.sd;

/** 512-byte sectors, as 128 ints with the bytes packed little-endian. */
public interface BlockDevice {
    /** Reads sector lba into buf[off .. off + 127]; false on an error. */
    boolean read(int lba, int[] buf, int off);

    /** Writes buf[off .. off + 127] to sector lba; false on an error. */
    boolean write(int lba, int[] buf, int off);
}
