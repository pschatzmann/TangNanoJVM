// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package arduino;

/** Host JVM stand-in for arduino.SPI: MOSI looped back to MISO (sim/tb_core.v). */
public final class SPI {
    private SPI() {}

    public static final int MSBFIRST = 1;
    public static final int LSBFIRST = 0;
    public static final int SPI_MODE0 = 0;
    public static final int SPI_MODE1 = 1;
    public static final int SPI_MODE2 = 2;
    public static final int SPI_MODE3 = 3;

    public static void setPins(int sckPin, int mosiPin, int misoPin) {}

    public static void begin() {}

    public static void end() {}

    public static void setFrequency(int hz) {}

    public static void setDataMode(int m) {}

    public static void setBitOrder(int order) {}

    public static int transfer(int value) {
        return value & 255;
    }

    public static int transfer16(int value) {
        return value & 0xFFFF;
    }

    public static void transfer(byte[] buffer, int offset, int length) {}

    public static void transfer(byte[] buffer) {}

    public static void write(byte[] buffer, int offset, int length) {}

    public static void write(byte[] buffer) {}

    public static void beginTransaction(SPISettings s) {}

    public static void endTransaction() {}
}
