// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package tinyjvm;

/**
 * USB keyboard and mouse through a CH9350L module in working state 2
 * (rtl/km_rx.v, I/O bus 26-30). The module's TXD goes to a header GPIO.
 *
 * Keyboard reports are compared with the previous one: each newly pressed
 * key becomes a key code: a character (with Shift, Caps Lock, AltGr and
 * Ctrl applied) or one of the KEY_ constants. A held key repeats after
 * 500 ms at about 30 Hz. US and German layouts. The mouse position is kept
 * by the hardware (clamped to the limits); button changes and the wheel are
 * also counted here.
 */
public final class Hid {
    private Hid() {}

    /** Key codes above the character range. */
    public static final int KEY_UP = 0x10001, KEY_DOWN = 0x10002, KEY_LEFT = 0x10003,
            KEY_RIGHT = 0x10004, KEY_HOME = 0x10005, KEY_END = 0x10006, KEY_PAGE_UP = 0x10007,
            KEY_PAGE_DOWN = 0x10008, KEY_INSERT = 0x10009, KEY_DELETE = 0x1000A,
            KEY_F1 = 0x10011;                      // F1..F12 = KEY_F1 .. KEY_F1 + 11
    public static final int ENTER = '\n', BACKSPACE = '\b', TAB = '\t', ESC = 27;

    public static final int US = 0, DE = 1;

    /** Mouse buttons. */
    public static final int LEFT = 1, RIGHT = 2, MIDDLE = 4;

    // usage 0x1E..0x38 (digits, Enter, Esc, Backspace, Tab, space, punctuation)
    private static final String US_N = "1234567890\n\u001b\b\t -=[]\\#;'`,./";
    private static final String US_S = "!@#$%^&*()\n\u001b\b\t _+{}|~:\"~<>?";
    private static final String DE_N = "1234567890\n\u001b\b\t \u00df\u00b4\u00fc+##\u00f6\u00e4^,.-";
    private static final String DE_S = "!\"\u00a7$%&/()=\n\u001b\b\t ?`\u00dc*''\u00d6\u00c4\u00b0;:_";

    private static int layout = US;
    private static boolean on, caps;
    private static final int[] prev = new int[6];      // keys of the last report
    private static int prevMod;
    private static final int[] queue = new int[32];    // key codes
    private static int qHead, qTail;
    private static int held, heldMod, wheel, clicks;
    private static int repeatAt;                       // micros of the next repeat
    private static int pendLen, pendPos;               // UTF-8 bytes for System.in
    private static final int[] pend = new int[3];

    /** Starts the receiver on header GPIO rxPin (0..15). */
    public static void begin(int rxPin) {
        Io.io(Io.KM_CTRL, 0x100 | (rxPin & 15));
        on = true;
    }

    public static void end() {
        Io.io(Io.KM_CTRL, 0);
        on = false;
    }

    public static boolean active() {
        return on;
    }

    /** US (default) or DE. */
    public static void setLayout(int l) {
        layout = l;
    }

    /** Reads the pending events; called by the other methods. */
    public static void poll() {
        if (!on) return;
        int e;
        while ((e = Io.io(Io.KM_EVENT, 0)) != 0) {
            int ty = e >>> 24;
            if (ty == 1) report(e, Io.io(Io.KM_EVENT, 0));
            else if (ty == 2) {
                wheel += (byte) (e >> 8);
                int b = e >> 16 & 7;
                if ((b & ~lastBtn & LEFT) != 0) clicks++;
                lastBtn = b;
            }
        }
        if (held != 0 && (Io.io(Io.MICROS, 0) - repeatAt) >= 0) {
            put(code(held, heldMod));
            repeatAt += 33333;
        }
    }

    private static int lastBtn;

    private static void report(int w0, int w1) {
        int mod = w0 >> 16 & 255;
        int[] k = {w0 >> 8 & 255, w0 & 255, w1 >>> 24, w1 >> 16 & 255, w1 >> 8 & 255, w1 & 255};
        for (int i = 0; i < 6; i++) {
            int u = k[i];
            if (u < 4) continue;
            boolean was = false;
            for (int j = 0; j < 6; j++) if (prev[j] == u) was = true;
            if (was) continue;
            if (u == 0x39) { caps = !caps; continue; }
            int c = code(u, mod);
            if (c != 0) {
                put(c);
                held = u;
                heldMod = mod;
                repeatAt = Io.io(Io.MICROS, 0) + 500000;
            }
        }
        boolean still = false;
        for (int i = 0; i < 6; i++) {
            if (k[i] == held) still = true;
            prev[i] = k[i];
        }
        if (!still) held = 0;
        else heldMod = mod;
        prevMod = mod;
    }

    private static void put(int c) {
        if (c == 0 || qTail - qHead >= queue.length) return;
        queue[qTail++ & 31] = c;
    }

    /** The key code of HID usage u with modifiers mod, 0 if none. */
    public static int code(int u, int mod) {
        boolean shift = (mod & 0x22) != 0, ctrl = (mod & 0x11) != 0, altGr = (mod & 0x40) != 0;
        if (u >= 0x04 && u <= 0x1D) {
            int c = 'a' + u - 4;
            if (layout == DE) {
                if (c == 'y') c = 'z';
                else if (c == 'z') c = 'y';
                if (altGr) return c == 'q' ? '@' : c == 'e' ? '\u20ac' : c == 'm' ? '\u00b5' : 0;
            }
            if (ctrl) return c & 0x1F;
            return shift != caps ? c - 32 : c;
        }
        if (u >= 0x1E && u <= 0x38) {
            if (layout == DE && altGr) {
                switch (u) {
                    case 0x1F: return '\u00b2';
                    case 0x20: return '\u00b3';
                    case 0x24: return '{';
                    case 0x25: return '[';
                    case 0x26: return ']';
                    case 0x27: return '}';
                    case 0x2D: return '\\';
                    case 0x30: return '~';
                    default: return 0;
                }
            }
            String t = layout == DE ? (shift ? DE_S : DE_N) : (shift ? US_S : US_N);
            return t.charAt(u - 0x1E);
        }
        if (u == 0x64) {                       // the key left of Z/Y (ISO keyboards)
            if (layout == DE) return altGr ? '|' : shift ? '>' : '<';
            return shift ? '|' : '\\';
        }
        if (u >= 0x3A && u <= 0x45) return KEY_F1 + u - 0x3A;
        switch (u) {
            case 0x49: return KEY_INSERT;
            case 0x4A: return KEY_HOME;
            case 0x4B: return KEY_PAGE_UP;
            case 0x4C: return KEY_DELETE;
            case 0x4D: return KEY_END;
            case 0x4E: return KEY_PAGE_DOWN;
            case 0x4F: return KEY_RIGHT;
            case 0x50: return KEY_LEFT;
            case 0x51: return KEY_DOWN;
            case 0x52: return KEY_UP;
            case 0x58: return ENTER;           // keypad Enter
            default: return 0;
        }
    }

    /** Key codes waiting. */
    public static int available() {
        poll();
        return qTail - qHead;
    }

    /** The next key code, or -1 if none. */
    public static int read() {
        poll();
        return qHead == qTail ? -1 : queue[qHead++ & 31];
    }

    /** For System.in: the next byte of the typed characters (UTF-8), or -1. */
    public static int readByte() {
        if (pendPos < pendLen) return pend[pendPos++];
        int c;
        do {
            c = read();
        } while (c > 0xFFFF);                  // special keys have no bytes
        if (c < 0x80) return c;
        if (c < 0x800) {
            pend[0] = 0x80 | (c & 63);
            pendLen = 1;
            pendPos = 0;
            return 0xC0 | c >> 6;
        }
        pend[0] = 0x80 | (c >> 6 & 63);
        pend[1] = 0x80 | (c & 63);
        pendLen = 2;
        pendPos = 0;
        return 0xE0 | c >> 12;
    }

    /** Modifier bits of the last keyboard report (bit 0 left Ctrl .. bit 7 right GUI). */
    public static int modifiers() {
        poll();
        return prevMod;
    }

    public static int mouseX() {
        return Io.io(Io.MOUSE, 0) & 0xFFF;
    }

    public static int mouseY() {
        return Io.io(Io.MOUSE, 0) >> 16 & 0xFFF;
    }

    /** LEFT, RIGHT, MIDDLE bits. */
    public static int buttons() {
        return Io.io(Io.MOUSE, 0) >> 28 & 7;
    }

    /** Wheel steps since the last call (positive: away from the user). */
    public static int wheel() {
        poll();
        int w = wheel;
        wheel = 0;
        return w;
    }

    /** Left-button presses since the last call. */
    public static int clicks() {
        poll();
        int c = clicks;
        clicks = 0;
        return c;
    }

    public static void moveTo(int x, int y) {
        Io.io(Io.MOUSE_WARP, (y & 0xFFF) << 16 | (x & 0xFFF));
    }

    /** The pointer stays in [0, xMax] x [0, yMax]. */
    public static void setLimits(int xMax, int yMax) {
        Io.io(Io.MOUSE_LIMIT, (yMax & 0xFFF) << 16 | (xMax & 0xFFF));
    }
}
