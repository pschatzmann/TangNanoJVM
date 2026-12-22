// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package arduino;

import tinyjvm.Io;

/**
 * SPI master (Arduino SPI API) on header GPIOs, driven by the hardware SPI
 * engine that also serves the SD card (rtl/spi_master.v; each I/O call
 * selects its target, so no locking is needed). Default SCK = GPIO 2
 * (pin 75), MOSI = GPIO 3 (pin 77), MISO = GPIO 4 (pin 27); setPins changes
 * them. Chip select: any pin with Arduino.digitalWrite. Modes 0-3, MSB or
 * LSB first, SCLK = 27 MHz / n (13.5 MHz at most; modes 1 and 3 at most
 * 9 MHz), 4 MHz by default. One I/O call per byte; transfer(byte[]) and
 * write move 4 bytes per call.
 */
public final class SPI {
    private SPI() {}

    public static final int MSBFIRST = 1;
    public static final int LSBFIRST = 0;
    public static final int SPI_MODE0 = 0;
    public static final int SPI_MODE1 = 1;
    public static final int SPI_MODE2 = 2;
    public static final int SPI_MODE3 = 3;

    private static int sck = 2, mosi = 3, miso = 4;   // GPIO numbers
    private static int mode;
    private static int div = 6;                      // SCLK = 27 MHz / (div + 1): 3.86 MHz
    private static boolean msb = true;

    /** Arduino pins (Arduino.GPIO0 + n) of SCK, MOSI and MISO. */
    public static void setPins(int sckPin, int mosiPin, int misoPin) {
        sck = sckPin - Arduino.GPIO0;
        mosi = mosiPin - Arduino.GPIO0;
        miso = misoPin - Arduino.GPIO0;
        config();
    }

    /** Connects SCK and MOSI to their pins (MISO becomes an input). */
    public static void begin() {
        Io.io(Io.GPIO_DIR, (1 << miso) << 16);
        config();
        Io.io(Io.SPI2_ENABLE, 1);
    }

    /** Releases the pins (they become GPIOs again). */
    public static void end() {
        Io.io(Io.SPI2_ENABLE, 0);
    }

    /** The highest clock not above hz (at least 106 kHz). */
    public static void setFrequency(int hz) {
        int d = hz <= 0 ? 255 : (27000000 + hz - 1) / hz - 1;
        div = d < 1 ? 1 : d > 255 ? 255 : d;
        config();
    }

    public static void setDataMode(int m) {
        mode = m & 3;
        config();
    }

    public static void setBitOrder(int order) {
        msb = order != LSBFIRST;
        config();
    }

    /** Applies clock, bit order and mode. */
    public static void beginTransaction(SPISettings s) {
        mode = s.dataMode & 3;
        msb = s.bitOrder != LSBFIRST;
        setFrequency(s.clock);
    }

    public static void endTransaction() {
    }

    private static void config() {
        int d = (mode & 1) != 0 && div < 2 ? 2 : div;   // CPHA 1: MISO needs a clock more
        Io.io(Io.SPI2_CONFIG, d << 16 | (msb ? 0 : 1 << 14) | mode << 12 | miso << 8 | mosi << 4 | sck);
    }

    /** Sends a byte and returns the byte received at the same time. */
    public static int transfer(int value) {
        return Io.io(Io.SPI2_XFER, value) & 255;
    }

    /** 16 bits, in the bit order (MSB first: high byte first). */
    public static int transfer16(int value) {
        if (msb) return (transfer(value >> 8) << 8) | transfer(value & 255);
        return transfer(value & 255) | (transfer(value >> 8) << 8);
    }

    /** Full duplex in place: each byte is replaced by the one received. */
    public static void transfer(byte[] buffer, int offset, int length) {
        exchange(buffer, offset, length, true);
    }

    public static void transfer(byte[] buffer) {
        exchange(buffer, 0, buffer.length, true);
    }

    /** Sends the bytes, ignoring what comes back. */
    public static void write(byte[] buffer, int offset, int length) {
        exchange(buffer, offset, length, false);
    }

    public static void write(byte[] buffer) {
        exchange(buffer, 0, buffer.length, false);
    }

    private static void exchange(byte[] b, int off, int len, boolean keep) {
        int i = off, end = off + len;
        for (; i + 4 <= end; i += 4) {                // 4 bytes per call, first byte in bits 7:0
            int r = Io.io(Io.SPI2_WRITE4,
                    (b[i] & 255) | (b[i + 1] & 255) << 8 | (b[i + 2] & 255) << 16 | b[i + 3] << 24);
            if (keep) {
                b[i] = (byte) r;
                b[i + 1] = (byte) (r >> 8);
                b[i + 2] = (byte) (r >> 16);
                b[i + 3] = (byte) (r >>> 24);
            }
        }
        for (; i < end; i++) {
            int r = transfer(b[i] & 255);
            if (keep) b[i] = (byte) r;
        }
    }
}
