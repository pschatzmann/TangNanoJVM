// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package tinyjvm;

/**
 * Host JVM stand-in for the I/O bus: LEDs, LED PWM, buttons (never pressed)
 * the microsecond counter and the GPIO (with the loopbacks of sim/tb_core.v)
 * behave like jvm_system; the keyboard/mouse receiver parses the bytes of
 * -Dkm.in=<hex> (the KM_IN lines of a core test) like rtl/km_rx.v once it
 * is enabled; the blitter (io 33-41) draws into an emulated frame buffer like
 * rtl/blitter.v, and with -Dfb.out=<file> the hash of frame buffer 1 (as
 * sim/tb_core.v computes it) is written there at exit; other devices answer 0.
 */
public final class Io {
    private Io() {}

    public static final int SPI_XFER = 0, SPI_READ4 = 1, SPI_CS = 2, SPI_DIV = 3, MICROS = 4,
            LOAD_ADDR = 5, LOAD = 6, TICK = 7, LEDS = 8, BUTTONS = 9, AUDIO_CTRL = 10, AUDIO_RATE = 11,
            AUDIO_LEVEL = 12, AUDIO_DATA = 13, SERIAL_READ = 14, SERIAL_AVAILABLE = 15, LED_PWM = 16,
            GPIO_DIR = 17, GPIO_OUT = 18, GPIO_IN = 19, SPI_WRITE4 = 20,
            SPI2_CONFIG = 21, SPI2_ENABLE = 22, SPI2_XFER = 23, SPI2_READ4 = 24, SPI2_WRITE4 = 25,
            KM_CTRL = 26, KM_EVENT = 27, MOUSE = 28, MOUSE_WARP = 29, MOUSE_LIMIT = 30,
            VIDEO_CTRL = 31, VIDEO_BASE = 32, BLIT_TARGET = 33, BLIT_CLIP0 = 34, BLIT_CLIP1 = 35,
            BLIT_COLOR = 36, BLIT_AA = 37, BLIT_POS = 38, BLIT_FILL = 39, BLIT_GLYPH = 40, BLIT_ROW = 41,
            BLIT_BUSY = 42, AUDIO_RING = 43, AUDIO_UNDERRUNS = 44;

    private static final int[] duty = new int[6];
    private static int dir, out;                 // GPIO registers

    // keyboard/mouse: all events of km.in at once (the FIFO is unbounded here)
    private static int kmCtrl, mx, my, mBtn, xMax = 639, yMax = 479, kmHead, kmTail;
    private static boolean kmParsed;
    private static final int[] kmFifo = new int[4096];

    private static void kmParse() {
        kmParsed = true;
        String h = System.getProperty("km.in", "");
        int n = h.length() / 2;
        int[] b = new int[n];
        for (int i = 0; i < n; i++) b[i] = Integer.parseInt(h.substring(2 * i, 2 * i + 2), 16);
        int i = 0;
        while (i + 2 < n) {
            if (b[i] != 0x57 || b[i + 1] != 0xAB) { i++; continue; }
            int ty = b[i + 2], len = ty == 1 ? 8 : ty == 2 ? 4 : ty == 0x80 ? 1 : -1;
            if (len < 0) { i += 2; continue; }
            i += 3;
            if (i + len > n) break;
            if (ty == 1) {
                kmFifo[kmTail++] = 0x01000000 | b[i] << 16 | b[i + 2] << 8 | b[i + 3];
                kmFifo[kmTail++] = b[i + 4] << 24 | b[i + 5] << 16 | b[i + 6] << 8 | b[i + 7];
            } else if (ty == 2) {
                mx = Math.max(0, Math.min(xMax, mx + (byte) b[i + 1]));
                my = Math.max(0, Math.min(yMax, my + (byte) b[i + 2]));
                if (b[i] != mBtn || b[i + 3] != 0) kmFifo[kmTail++] = 0x02000000 | b[i] << 16 | b[i + 3] << 8;
                mBtn = b[i];
            }
            i += len;
        }
    }

    // ---- blitter emulation (rtl/blitter.v), SDRAM words 0x180000 - 0x1FFFFF
    private static final int FB_BASE = 0x180000;
    private static int[] fb;
    private static int frames, target, cx0, cy0, cx1 = 640, cy1 = 480, col, c1, c2, px, py, bw, bh;
    private static boolean glyph, half;
    private static long bits;

    private static void blit(int reg, int v) {
        if (fb == null) {
            fb = new int[0x80000];
            final String out = System.getProperty("fb.out");
            if (out != null) Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                int h = 0;
                for (int i = 0; i < 480 * 320; i++) h = h * 31 + fb[0x1BC000 - FB_BASE + (i / 320) * 512 + i % 320];
                try (java.io.FileWriter w = new java.io.FileWriter(out)) {
                    w.write(String.format("%08x%n", h));
                } catch (java.io.IOException e) {
                    throw new RuntimeException(e);
                }
            }));
        }
        switch (reg) {
            case 0: target = (v >> 2) & 0x1FFFFF; break;
            case 1: cx0 = v & 0x3FF; cy0 = v >> 16 & 0x3FF; break;
            case 2: cx1 = v & 0x3FF; cy1 = v >> 16 & 0x3FF; break;
            case 3: col = v & 0xFFFF; break;
            case 4: c1 = v & 0xFFFF; c2 = v >>> 16; break;
            case 5: px = v << 20 >> 20; py = v << 4 >> 20; break;
            case 6:
                bw = v & 0xFFF;
                bh = v >> 16 & 0xFFF;
                glyph = false;
                if (bw != 0 && bh != 0) for (int r = 0; r < bh; r++) row(py + r);
                break;
            case 7: bw = v & 63; glyph = true; half = false; break;
            case 8:
                if (!glyph) break;
                if (bw > 16 && !half) {
                    bits = (bits & ~0xFFFFFFFFL) | (v & 0xFFFFFFFFL);
                    half = true;
                } else {
                    if (bw > 16) bits = (bits & 0xFFFFFFFFL) | ((long) v << 32);
                    else bits = (bits & ~0xFFFFFFFFL) | (v & 0xFFFFFFFFL);
                    half = false;
                    row(py);
                    py = (py + 1) << 20 >> 20;
                }
                break;
            default:
        }
    }

    private static void row(int y) {
        int xs = px, xe = px + bw;
        int xa = Math.max(xs, cx0), xb = Math.min(xe, cx1);
        if (y < cy0 || y >= cy1 || xa >= xb || y > 479) return;
        for (int w = xa >> 1; w <= (xb - 1) >> 1; w++) {
            int p0 = 2 * w, p1 = 2 * w + 1;
            int a0 = glyph ? (int) (bits >>> (2 * ((p0 - xs) & 31))) & 3 : 3;
            int a1 = glyph ? (int) (bits >>> (2 * ((p0 - xs + 1) & 31))) & 3 : 3;
            int i = target + y * 512 + w - FB_BASE;
            if (p0 >= xa && p0 < xb && a0 != 0) fb[i] = (fb[i] & 0xFFFF0000) | pick(a0);
            if (p1 >= xa && p1 < xb && a1 != 0) fb[i] = (fb[i] & 0xFFFF) | pick(a1) << 16;
        }
    }

    private static int pick(int a) {
        return a == 3 ? col : a == 2 ? c2 : c1;
    }

    public static int io(int addr, int value) {
        switch (addr) {
            case MICROS:
                return (int) (System.nanoTime() / 1000);
            case LEDS: {
                int old = 0;
                for (int i = 0; i < 6; i++) {
                    if (duty[i] != 0) old |= 1 << i;
                    duty[i] = (value >> i & 1) != 0 ? 255 : 0;
                }
                return old;
            }
            case LED_PWM: {
                int led = (value >> 8) & 7;
                if (led >= 6) return 0;
                int old = duty[led];
                duty[led] = value & 255;
                return old;
            }
            case SERIAL_READ:
                return -1;
            case GPIO_DIR: {
                int old = dir, m = value >>> 16;
                dir = (dir & ~m) | (value & m);
                return old;
            }
            case GPIO_OUT: {
                int old = out, m = value >>> 16;
                out = (out & ~m) | (value & m);
                return old;
            }
            case GPIO_IN: {                          // like sim/tb_core.v: pull-ups,
                int pin = (~dir | out) & 0xFFFF;     // loopbacks 3 -> 4 and 6 -> 7
                pin = (pin & ~0x90) | ((pin >> 3 & 1) << 4) | ((pin >> 6 & 1) << 7);
                return pin;
            }
            case KM_CTRL: {
                int old = kmCtrl;
                kmCtrl = value & 0x10F;
                if ((value & 0x100) != 0 && !kmParsed) kmParse();
                return old;
            }
            case KM_EVENT:
                return kmHead == kmTail ? 0 : kmFifo[kmHead++];
            case MOUSE:
                return (mBtn & 7) << 28 | my << 16 | mx;
            case MOUSE_WARP:
                mx = value & 0xFFF;
                my = value >> 16 & 0xFFF;
                return 0;
            case VIDEO_CTRL:
                return frames++ & 0xFFFF;               // present() sees a new frame
            case BLIT_TARGET: case BLIT_CLIP0: case BLIT_CLIP1: case BLIT_COLOR: case BLIT_AA:
            case BLIT_POS: case BLIT_FILL: case BLIT_GLYPH: case BLIT_ROW:
                blit(addr - BLIT_TARGET, value);
                return 0;
            case MOUSE_LIMIT:
                xMax = value & 0xFFF;
                yMax = value >> 16 & 0xFFF;
                return 0;
            default:
                return 0;
        }
    }
}
