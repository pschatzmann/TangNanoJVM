// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package tinyjvm;

/**
 * The I/O bus of the core: one native, decoded by rtl/jvm_system.v. The
 * core waits until the device answers.
 */
public final class Io {
    private Io() {}

    /** SPI: exchange one byte; returns the received byte. */
    public static final int SPI_XFER = 0;
    /** SPI: read 4 bytes (sending 0xFF); returns them little-endian (first byte in bits 7:0). */
    public static final int SPI_READ4 = 1;
    /** SPI chip select: 1 selected, 0 deselected. */
    public static final int SPI_CS = 2;
    /** SPI clock divider: SCLK = clock / (2 * (div + 1)); 67 = 397 kHz, 1 = 13.5 MHz at 54 MHz. */
    public static final int SPI_DIV = 3;
    /** Microsecond counter (32 bits, wraps after about 71 minutes). */
    public static final int MICROS = 4;
    /** Class loader: byte address of a class file in memory (see Rt.define). */
    public static final int LOAD_ADDR = 5;
    /** Class loader: load one class of value bytes; returns {error[19:16], class id[15:0]}. */
    public static final int LOAD = 6;
    /** Timer tick period in microseconds (0 = off); each tick calls Rt.tick (thread switch). */
    public static final int TICK = 7;
    /** User LEDs: value bits 5:0, 1 = on (replaces the status display); returns the old value. */
    public static final int LEDS = 8;
    /** Buttons: returns {S2, S1}, 1 = pressed. */
    public static final int BUTTONS = 9;
    /** Audio control: {mono, enable}; enable 0 empties the FIFO and the ring and turns the amplifier off. Returns the audio clock in Hz (0: no I2S engine). */
    public static final int AUDIO_CTRL = 10;
    /** Audio rate: BCLK half period in audio clock cycles (1..255; rate = clock / (128 n)). */
    public static final int AUDIO_RATE = 11;
    /** Audio level: words queued in the ring and the FIFO. */
    public static final int AUDIO_LEVEL = 12;
    /** Audio ring write index (free running, 16 bits); returns the read index (words fetched). */
    public static final int AUDIO_DATA = 13;
    /** Serial input: the next received byte, or -1 if none. */
    public static final int SERIAL_READ = 14;
    /** Serial input: bytes waiting (0..512; more are dropped). */
    public static final int SERIAL_AVAILABLE = 15;
    /** LED PWM: value = (led << 8) | duty (255 = always on); returns the old duty. */
    public static final int LED_PWM = 16;
    /** GPIO direction (1 = output): value = (mask << 16) | bits; returns the old register. */
    public static final int GPIO_DIR = 17;
    /** GPIO output levels: value = (mask << 16) | bits; returns the old register. */
    public static final int GPIO_OUT = 18;
    /** GPIO input: the 16 pin levels (pulled up when not driven). */
    public static final int GPIO_IN = 19;
    /** SPI write: sends the 4 bytes of the value, low byte first. */
    public static final int SPI_WRITE4 = 20;
    /** Header SPI configuration: {div[23:16], LSB first[14], CPOL[13], CPHA[12], MISO[11:8], MOSI[7:4], SCK[3:0]} (GPIO numbers). */
    public static final int SPI2_CONFIG = 21;
    /** Header SPI: 1 = SCK and MOSI drive their pins; returns the old value. */
    public static final int SPI2_ENABLE = 22;
    /** Header SPI: exchange one byte; returns the received byte. */
    public static final int SPI2_XFER = 23;
    /** Header SPI: read 4 bytes (sending 0xFF), first byte in bits 7:0. */
    public static final int SPI2_READ4 = 24;
    /** Header SPI: exchange the 4 bytes of the value, low byte first; returns the bytes received. */
    public static final int SPI2_WRITE4 = 25;
    /** Keyboard/mouse (CH9350): {enable[8], RX pin[3:0]}; returns the old value. */
    public static final int KM_CTRL = 26;
    /** Keyboard/mouse: next event word, 0 if none (see tinyjvm.Hid). */
    public static final int KM_EVENT = 27;
    /** Mouse: {buttons[30:28], y[27:16], x[11:0]}. */
    public static final int MOUSE = 28;
    /** Mouse warp: {y[27:16], x[11:0]}. */
    public static final int MOUSE_WARP = 29;
    /** Mouse limits: {ymax[27:16], xmax[11:0]} (reset 639 x 479). */
    public static final int MOUSE_LIMIT = 30;
    /** Video (HDMI builds): {cursor[1], enable[0]}; returns the frame count. */
    public static final int VIDEO_CTRL = 31;
    /** Video: byte address of the front buffer (taken at the next frame). */
    public static final int VIDEO_BASE = 32;
    /** Blitter registers (see rtl/blitter.v); writes wait while it draws. */
    public static final int BLIT_TARGET = 33, BLIT_CLIP0 = 34, BLIT_CLIP1 = 35, BLIT_COLOR = 36,
            BLIT_AA = 37, BLIT_POS = 38, BLIT_FILL = 39, BLIT_GLYPH = 40, BLIT_ROW = 41;
    /** Blitter: 1 while drawing. */
    public static final int BLIT_BUSY = 42;
    /** Audio ring: byte address (128-byte aligned) | log2 of the size in words (5..15). */
    public static final int AUDIO_RING = 43;
    /** Audio underruns: silent frames since the first sample; value bit 0 = 1 clears (counting restarts at the next sample). */
    public static final int AUDIO_UNDERRUNS = 44;

    /** One bus transaction: write value to device addr, return its answer. */
    public static native int io(int addr, int value);
}
