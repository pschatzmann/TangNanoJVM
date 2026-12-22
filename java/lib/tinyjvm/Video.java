// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package tinyjvm;

/**
 * HDMI output, 640 x 480 RGB565 (a build with make JVM=1 HDMI=1; elsewhere
 * frames() stays 0). Two frame buffers in SDRAM at 0x600000 and 0x6F0000
 * (2 KB per line): the program draws into the back buffer with the blitter
 * (rtl/blitter.v) and present() shows it at the next frame. Colours are
 * RGB565; rgb() converts 0xRRGGBB.
 */
public final class Video {
    private Video() {}

    public static final int WIDTH = 640, HEIGHT = 480;
    private static final int BUF0 = 0x600000, BUF1 = 0x6F0000;
    private static int back = BUF1;
    private static int ctrl;

    /** Turns the output on, showing buffer 0; drawing goes to buffer 1. */
    public static void begin() {
        Io.io(Io.VIDEO_BASE, BUF0);
        back = BUF1;
        Io.io(Io.BLIT_TARGET, back);
        unclip();
        ctrl |= 1;
        Io.io(Io.VIDEO_CTRL, ctrl);
    }

    public static void end() {
        ctrl = 0;
        Io.io(Io.VIDEO_CTRL, 0);
    }

    /** Shows the mouse pointer (tinyjvm.Hid) as a hardware cursor. */
    public static void cursor(boolean on) {
        ctrl = on ? ctrl | 2 : ctrl & ~2;
        Io.io(Io.VIDEO_CTRL, ctrl);
    }

    /** Frames shown since reset (16 bits, wraps). */
    public static int frames() {
        return Io.io(Io.VIDEO_CTRL, ctrl) & 0xFFFF;
    }

    /**
     * Shows the back buffer from the next frame on, waits for that frame and
     * makes the other buffer the back buffer.
     */
    public static void present() {
        while (Io.io(Io.BLIT_BUSY, 0) != 0) Thread.yield();
        Io.io(Io.VIDEO_BASE, back);
        int f = frames();
        while (frames() == f) Thread.yield();
        back = back == BUF0 ? BUF1 : BUF0;
        Io.io(Io.BLIT_TARGET, back);
    }

    /** Draws into the front buffer as well, e.g. for programs that never present(). */
    public static void drawToFront() {
        Io.io(Io.BLIT_TARGET, back == BUF0 ? BUF1 : BUF0);
    }

    public static int rgb(int rgb) {
        return (rgb >> 8 & 0xF800) | (rgb >> 5 & 0x07E0) | (rgb >> 3 & 0x001F);
    }

    /** Drawing is limited to [x0, x1) x [y0, y1). */
    public static void clip(int x0, int y0, int x1, int y1) {
        Io.io(Io.BLIT_CLIP0, y0 << 16 | x0);
        Io.io(Io.BLIT_CLIP1, y1 << 16 | x1);
    }

    public static void unclip() {
        clip(0, 0, WIDTH, HEIGHT);
    }

    /** Fills a rectangle (RGB565). */
    public static void fill(int x, int y, int w, int h, int c565) {
        if (w <= 0 || h <= 0) return;
        Io.io(Io.BLIT_COLOR, c565);
        Io.io(Io.BLIT_POS, (y & 0xFFF) << 16 | (x & 0xFFF));
        Io.io(Io.BLIT_FILL, h << 16 | w);
    }

    public static void clear(int c565) {
        fill(0, 0, WIDTH, HEIGHT, c565);
    }

    /**
     * The colours of a glyph: alpha 3 = c, 1 and 2 = a third and two thirds
     * of the way from the background bg to c (RGB565).
     */
    public static void glyphColors(int c, int bg) {
        Io.io(Io.BLIT_COLOR, c);
        Io.io(Io.BLIT_AA, mix(bg, c, 2) << 16 | mix(bg, c, 1));
    }

    // (bg * (3 - a) + c * a) / 3 per channel
    private static int mix(int bg, int c, int a) {
        int r = ((bg >> 11) * (3 - a) + (c >> 11) * a) / 3;
        int g = ((bg >> 5 & 63) * (3 - a) + (c >> 5 & 63) * a) / 3;
        int b = ((bg & 31) * (3 - a) + (c & 31) * a) / 3;
        return r << 11 | g << 5 | b;
    }

    /** Starts a glyph of width w (1..32) at (x, y); then call row() once per row (and word). */
    public static void glyph(int x, int y, int w) {
        Io.io(Io.BLIT_POS, (y & 0xFFF) << 16 | (x & 0xFFF));
        Io.io(Io.BLIT_GLYPH, w);
    }

    /** 16 pixels of a glyph row, 2 bits each (pixel 0 in bits 1:0); 2 words for w > 16. */
    public static void row(int bits) {
        Io.io(Io.BLIT_ROW, bits);
    }
}
