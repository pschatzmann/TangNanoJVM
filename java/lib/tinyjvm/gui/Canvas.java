// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package tinyjvm.gui;

import tinyjvm.Hid;
import tinyjvm.Video;

/**
 * The drawing primitives of the device. Colors are 0xRRGGBB. Fonts: BODY, TITLE, HEADLINE
 * (Lato 12, 16 and 32 px).
 *
 * TangNanoJVM version: draws through the blitter into the HDMI frame buffer (tinyjvm.Video,
 * double buffered) inside a viewport, by default the 240 x 320 area in the middle of the
 * 640 x 480 screen, so the programs written for the 240 x 320 display run unchanged
 * (setViewport changes it). Input: a USB mouse and keyboard through a CH9350 module
 * (tinyjvm.Hid, RX on header GPIO 0 unless setInputPin says otherwise): the left button is
 * the touch, the pointer is the hardware cursor.
 *
 * Text is anti-aliased against the colour of the last filled rectangle under it (widgets
 * paint their background first), or the surface colour.
 */
public final class Canvas {
    public static final int BODY = 0;
    public static final int TITLE = 1;
    public static final int HEADLINE = 2;

    private static final int SURFACE = 0xFEF7FF;

    private Canvas() {
    }

    private static int vx = 200, vy = 80, vw = 240, vh = 320;   // viewport on the screen
    private static int inputPin = 0;
    private static boolean opened;
    private static Font[] fonts;

    // clip stack (viewport coordinates), the current clip in screen coordinates
    private static final int[] clips = new int[4 * 16];
    private static int depth;
    private static int cx0, cy0, cx1, cy1;

    // the last fills (viewport coordinates and colour), newest last, for the text background
    private static final int FILLS = 32;
    private static final int[] fills = new int[5 * FILLS];
    private static int nfills, fillPos;

    /** Where the canvas is on the 640 x 480 screen (call before open()). */
    public static void setViewport(int x, int y, int width, int height) {
        vx = x;
        vy = y;
        vw = width;
        vh = height;
        if (opened) applyClip();
    }

    /** The header GPIO of the CH9350's TXD (call before open()); -1: no keyboard and mouse. */
    public static void setInputPin(int gpio) {
        inputPin = gpio;
    }

    // Opens the display. Returns false if it cannot be opened.
    public static boolean open() {
        if (!opened) {
            fonts = new Font[] {
                new Font(Lato12.ASCENT, Lato12.DESCENT, Lato12.GAP, Lato12.FALLBACK, Lato12.G, Lato12.K, Lato12.B),
                new Font(Lato16.ASCENT, Lato16.DESCENT, Lato16.GAP, Lato16.FALLBACK, Lato16.G, Lato16.K, Lato16.B),
                new Font(Lato32.ASCENT, Lato32.DESCENT, Lato32.GAP, Lato32.FALLBACK, Lato32.G, Lato32.K, Lato32.B),
            };
            Video.begin();
            Video.clear(0);
            Video.drawToFront();
            Video.clear(0);
            Video.begin();
            if (inputPin >= 0 && !Hid.active()) Hid.begin(inputPin);
            Hid.setLimits(Video.WIDTH - 1, Video.HEIGHT - 1);
            Hid.moveTo(vx + vw / 2, vy + vh / 2);
            Video.cursor(inputPin >= 0);
            opened = true;
        }
        depth = 0;
        applyClip();
        return true;
    }

    // Processes the window events; returns false once the window is closed (never here).
    public static boolean pump() {
        Hid.poll();
        return true;
    }

    // The next raw input event (type << 24 | code), or -1: type 1 is a typed character, type 2 a key.
    static int event() {
        for (int c = Hid.read(); c >= 0; c = Hid.read()) {
            if (c == '\b') return 2 << 24 | 8;
            if (c == '\n') return 2 << 24 | 13;
            if (c >= ' ' && c <= 0xFFFF) return 1 << 24 | c;
        }
        return -1;
    }

    public static int width() {
        return vw;
    }

    public static int height() {
        return vh;
    }

    public static void clear(int rgb) {
        nfills = 0;
        fillRect(0, 0, vw, vh, rgb);
    }

    public static void fillRect(int x, int y, int width, int height, int rgb) {
        if (width <= 0 || height <= 0) return;
        int i = 5 * fillPos;
        fills[i] = x;
        fills[i + 1] = y;
        fills[i + 2] = width;
        fills[i + 3] = height;
        fills[i + 4] = rgb;
        fillPos = (fillPos + 1) % FILLS;
        if (nfills < FILLS) nfills++;
        Video.fill(vx + x, vy + y, width, height, Video.rgb(rgb));
    }

    // corner insets per radius: row i of a corner starts inset[i] pixels in
    private static int[][] insets = new int[65][];

    private static int[] insets(int r) {
        int[] t = r < insets.length ? insets[r] : null;
        if (t != null) return t;
        t = new int[r];
        for (int i = 0; i < r; i++) {
            int d = 2 * (r - i) - 1;                    // 2 * distance of the row centre
            int s = isqrt(4 * r * r - d * d);           // 2 * half chord
            t[i] = r - (s + 1) / 2;
        }
        if (r < insets.length) insets[r] = t;
        return t;
    }

    private static int isqrt(int v) {
        int r = 0;
        for (int b = 1 << 14; b != 0; b >>= 1) {
            int t = r + b;
            if (t * t <= v) r = t;
        }
        return r;
    }

    public static void fillRoundRect(int x, int y, int width, int height, int radius, int rgb) {
        if (width <= 0 || height <= 0) return;
        int r = radius;
        if (2 * r > width) r = width / 2;
        if (2 * r > height) r = height / 2;
        if (r <= 0) {
            fillRect(x, y, width, height, rgb);
            return;
        }
        fillRect(x, y + r, width, height - 2 * r, rgb);  // also the text background
        int[] t = insets(r);
        int c = Video.rgb(rgb);
        for (int i = 0; i < r; i++) {
            int in = t[i];
            Video.fill(vx + x + in, vy + y + i, width - 2 * in, 1, c);
            Video.fill(vx + x + in, vy + y + height - 1 - i, width - 2 * in, 1, c);
        }
    }

    public static void text(int font, String text, int x, int y, int rgb) {
        Font f = fonts[font];
        int px = x + 1, py = y + f.ascent / 2;
        int bg = SURFACE;
        for (int n = 0, i = fillPos; n < nfills; n++) {           // newest first
            i = (i + FILLS - 1) % FILLS;
            int j = 5 * i;
            if (px >= fills[j] && px < fills[j] + fills[j + 2] && py >= fills[j + 1] && py < fills[j + 1] + fills[j + 3]) {
                bg = fills[j + 4];
                break;
            }
        }
        f.draw(text, vx + x, vy + y, Video.rgb(rgb), Video.rgb(bg));
    }

    public static int textWidth(int font, String text) {
        return fonts[font].width(text);
    }

    public static int textHeight(int font) {
        return fonts[font].lineHeight();
    }

    // Limits the drawing to a rectangle (nested clips intersect) until unclip().
    public static void clip(int x, int y, int width, int height) {
        if (depth < 16) {
            int i = 4 * depth++;
            clips[i] = x;
            clips[i + 1] = y;
            clips[i + 2] = x + width;
            clips[i + 3] = y + height;
        }
        applyClip();
    }

    public static void unclip() {
        if (depth > 0) depth--;
        applyClip();
    }

    private static void applyClip() {
        int x0 = 0, y0 = 0, x1 = vw, y1 = vh;
        for (int i = 0; i < 4 * depth; i += 4) {
            if (clips[i] > x0) x0 = clips[i];
            if (clips[i + 1] > y0) y0 = clips[i + 1];
            if (clips[i + 2] < x1) x1 = clips[i + 2];
            if (clips[i + 3] < y1) y1 = clips[i + 3];
        }
        if (x1 < x0) x1 = x0;
        if (y1 < y0) y1 = y0;
        cx0 = vx + x0;
        cy0 = vy + y0;
        cx1 = vx + x1;
        cy1 = vy + y1;
        if (cx0 < 0) cx0 = 0;
        if (cy0 < 0) cy0 = 0;
        if (cx1 > Video.WIDTH) cx1 = Video.WIDTH;
        if (cy1 > Video.HEIGHT) cy1 = Video.HEIGHT;
        Video.clip(cx0, cy0, cx1, cy1);
    }

    public static void present() {
        Video.present();
    }

    // Whether the screen is touched, and where (valid when touched).
    static boolean touched() {
        return (Hid.buttons() & Hid.LEFT) != 0;
    }

    static int touchX() {
        return Hid.mouseX() - vx;
    }

    static int touchY() {
        return Hid.mouseY() - vy;
    }
}
