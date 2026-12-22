// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package tinyjvm.sd;

import tinyjvm.Io;

/**
 * microSD card in SPI mode on the raw SPI master (rtl/spi_master.v):
 * CMD0, CMD8, ACMD41, CMD58 at about 400 kHz, then single-block reads
 * (CMD17) at 13.5 MHz. SDHC/SDXC use block addresses, SDSC byte addresses.
 * CRCs are off (only CMD0 and CMD8 carry their fixed CRCs). Read-only so
 * far.
 */
public final class SdCard implements BlockDevice {
    private boolean sdhc;
    private boolean ready;

    /** Initialises the card; false if there is none or it does not answer. */
    public boolean init() {
        Io.io(Io.SPI_DIV, 67);                        // <= 400 kHz until initialised
        Io.io(Io.SPI_CS, 0);
        for (int i = 0; i < 10; i++) Io.io(Io.SPI_XFER, 0xFF);   // >= 74 clocks
        Io.io(Io.SPI_CS, 1);
        boolean ok = false;
        if (command(0, 0, 0x95) == 0x01) {
            boolean v2 = command(8, 0x1AA, 0x87) == 0x01;
            if (v2) {
                int r7 = 0;
                for (int i = 0; i < 4; i++) r7 = (r7 << 8) | Io.io(Io.SPI_XFER, 0xFF);
                v2 = (r7 & 0xFFF) == 0x1AA;
            }
            int r = 0xFF;
            for (int i = 0; i < 2000 && r != 0; i++) {
                command(55, 0, 0x01);
                r = command(41, v2 ? 0x40000000 : 0, 0x01);
            }
            if (r == 0) {
                sdhc = false;
                if (v2 && command(58, 0, 0x01) == 0) {
                    int ocr = 0;
                    for (int i = 0; i < 4; i++) ocr = (ocr << 8) | Io.io(Io.SPI_XFER, 0xFF);
                    sdhc = (ocr & 0x40000000) != 0;
                }
                ok = sdhc || command(16, 512, 0x01) == 0;
            }
        }
        deselect();
        if (ok) Io.io(Io.SPI_DIV, 1);
        ready = ok;
        return ok;
    }

    /** Block (SDHC) or byte (SDSC) addressing. */
    public boolean isSdhc() {
        return sdhc;
    }

    public boolean read(int lba, int[] buf, int off) {
        if (!ready) return false;
        Io.io(Io.SPI_CS, 1);
        boolean ok = command(17, sdhc ? lba : lba << 9, 0x01) == 0;
        if (ok) {
            int t = 0xFF;
            for (int i = 0; i < 100000 && t == 0xFF; i++) t = Io.io(Io.SPI_XFER, 0xFF);
            ok = t == 0xFE;
            if (ok) {
                for (int i = 0; i < 128; i++) buf[off + i] = Io.io(Io.SPI_READ4, 0);
                Io.io(Io.SPI_XFER, 0xFF);             // CRC
                Io.io(Io.SPI_XFER, 0xFF);
            }
        }
        deselect();
        return ok;
    }

    /** Writes buf[off .. off + 127] to sector lba (CMD24); false on an error. */
    public boolean write(int lba, int[] buf, int off) {
        if (!ready) return false;
        Io.io(Io.SPI_CS, 1);
        boolean ok = command(24, sdhc ? lba : lba << 9, 0x01) == 0;
        if (ok) {
            Io.io(Io.SPI_XFER, 0xFF);
            Io.io(Io.SPI_XFER, 0xFE);                 // data token
            for (int i = 0; i < 128; i++) Io.io(Io.SPI_WRITE4, buf[off + i]);
            Io.io(Io.SPI_XFER, 0xFF);                 // CRC (not checked in SPI mode)
            Io.io(Io.SPI_XFER, 0xFF);
            int r = 0xFF;
            for (int i = 0; i < 10 && r == 0xFF; i++) r = Io.io(Io.SPI_XFER, 0xFF);
            ok = (r & 0x1F) == 0x05;                  // data accepted
            int b = 0;                                // busy while the card holds MISO low
            for (int i = 0; i < 1000000 && b != 0xFF; i++) b = Io.io(Io.SPI_XFER, 0xFF);
            ok &= b == 0xFF;
        }
        deselect();
        return ok;
    }

    // command frame; returns R1 (0xFF: no answer). CS must be active.
    private static int command(int cmd, int arg, int crc) {
        Io.io(Io.SPI_XFER, 0xFF);
        Io.io(Io.SPI_XFER, 0x40 | cmd);
        Io.io(Io.SPI_XFER, arg >>> 24);
        Io.io(Io.SPI_XFER, (arg >>> 16) & 0xFF);
        Io.io(Io.SPI_XFER, (arg >>> 8) & 0xFF);
        Io.io(Io.SPI_XFER, arg & 0xFF);
        Io.io(Io.SPI_XFER, crc);
        int r = 0xFF;
        for (int i = 0; i < 10 && (r & 0x80) != 0; i++) r = Io.io(Io.SPI_XFER, 0xFF);
        return r;
    }

    private static void deselect() {
        Io.io(Io.SPI_CS, 0);
        Io.io(Io.SPI_XFER, 0xFF);                     // release MISO
    }
}
