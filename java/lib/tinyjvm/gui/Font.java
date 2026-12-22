// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package tinyjvm.gui;

import tinyjvm.Video;

/**
 * A font made by tools/fonts.py (class Lato12, ...): Latin-1 glyphs with
 * 2-bit coverage, kerning, drawn by the blitter (tinyjvm.Video.glyph).
 * (x, y) of draw() is the top of the line box; the baseline is ascent
 * pixels below it, as in TinyFonts.
 */
final class Font {
    final int ascent, descent, gap;
    private final String g, k;
    private final String[] b;
    private final int[] map = new int[256];       // code point -> glyph index + 1
    private int euro, fallback;

    Font(int ascent, int descent, int gap, int fallbackCp, String g, String k, String[] b) {
        this.ascent = ascent;
        this.descent = descent;
        this.gap = gap;
        this.g = g;
        this.k = k;
        this.b = b;
        for (int i = 0, n = g.length() / 7; i < n; i++) {
            int cp = g.charAt(7 * i);
            if (cp < 256) map[cp] = i + 1;
            else if (cp == 0x20AC) euro = i + 1;
        }
        fallback = fallbackCp < 256 ? map[fallbackCp] : 0;
        if (fallback == 0) fallback = map['?'];
    }

    int lineHeight() {
        return ascent + descent + gap;
    }

    // glyph index of a code point (the fallback glyph if there is none), or -1
    private int glyph(int cp) {
        int i = cp < 256 ? map[cp] : cp == 0x20AC ? euro : 0;
        if (i == 0) i = fallback;
        return i - 1;
    }

    // kerning adjustment between two code points
    private int kern(int l, int r) {
        int lo = 0, hi = k.length() / 3 - 1;
        while (lo <= hi) {
            int m = (lo + hi) >>> 1;
            int ml = k.charAt(3 * m), mr = k.charAt(3 * m + 1);
            if (ml < l || (ml == l && mr < r)) lo = m + 1;
            else if (ml == l && mr == r) return (short) k.charAt(3 * m + 2);
            else hi = m - 1;
        }
        return 0;
    }

    int width(String s) {
        int w = 0, prev = -1;
        for (int i = 0; i < s.length(); i++) {
            int cp = s.charAt(i);
            int gi = glyph(cp);
            if (gi < 0) continue;
            if (prev >= 0) w += kern(prev, cp);
            w += g.charAt(7 * gi + 6);
            prev = cp;
        }
        return w;
    }

    /** Draws s with its top-left corner at (x, y) in screen pixels; colours are RGB565. */
    void draw(String s, int x, int y, int c565, int bg565) {
        Video.glyphColors(c565, bg565);
        int base = y + ascent, prev = -1;
        for (int i = 0; i < s.length(); i++) {
            int cp = s.charAt(i);
            int gi = glyph(cp);
            if (gi < 0) continue;
            if (prev >= 0) x += kern(prev, cp);
            prev = cp;
            int e = 7 * gi;
            int off = g.charAt(e + 1), w = g.charAt(e + 2), h = g.charAt(e + 3);
            if (w != 0 && h != 0) {
                int x0 = x + g.charAt(e + 4) - 128, y0 = base - (g.charAt(e + 5) - 128);
                int nw = (w + 15) >> 4;                    // words per row
                for (int c = 0; c < nw; c += 2) {          // chunks of 32 pixels
                    int cw = w - 16 * c;
                    if (cw > 32) cw = 32;
                    Video.glyph(x0 + 16 * c, y0, cw);
                    int two = cw > 16 ? 1 : 0;
                    for (int r = 0; r < h; r++) {
                        int o = off + 2 * (r * nw + c);
                        for (int j = 0; j <= two; j++, o += 2) {
                            String bs = b[o >> 14];
                            int q = o & 16383;
                            Video.row(bs.charAt(q) | bs.charAt(q + 1) << 16);
                        }
                    }
                }
            }
            x += g.charAt(e + 6);
        }
    }
}
