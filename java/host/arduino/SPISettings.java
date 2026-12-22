// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package arduino;

/** Clock, bit order and mode for SPI.beginTransaction (Arduino API). */
public final class SPISettings {
    final int clock, bitOrder, dataMode;

    public SPISettings(int clock, int bitOrder, int dataMode) {
        this.clock = clock;
        this.bitOrder = bitOrder;
        this.dataMode = dataMode;
    }

    /** 4 MHz, MSB first, mode 0. */
    public SPISettings() {
        this(4000000, SPI.MSBFIRST, SPI.SPI_MODE0);
    }
}
