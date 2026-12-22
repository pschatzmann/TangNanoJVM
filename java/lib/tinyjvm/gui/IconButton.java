// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// From TinyJVM (lib/java/tinyjvm/gui).
package tinyjvm.gui;

// A round button with only an icon. The icons are drawn with the primitives: "plus", "minus",
// "menu", "check", "close" and "search". The variant is STANDARD, FILLED or TONAL.
public class IconButton extends Widget {
    public static final int STANDARD = 0;
    public static final int FILLED = 1;
    public static final int TONAL = 2;

    private static final int FILLED_BACKGROUND = 0x6750A4;
    private static final int TONAL_BACKGROUND = 0xE8DEF8;
    private static final int ICON_ON_FILLED = 0xFFFFFF;
    private static final int ICON = 0x1D1B20;

    private final String icon;
    private final int variant;
    private Runnable onClick;
    private boolean down;

    public IconButton(int x, int y, int size, String icon, int variant) {
        super(x, y, size, size);
        this.icon = icon;
        this.variant = variant;
    }

    public void setOnClick(Runnable handler) {
        onClick = handler;
    }

    @Override
    protected void paint(int ox, int oy) {
        absX = ox + x;
        absY = oy + y;
        int background = variant == FILLED ? FILLED_BACKGROUND : variant == TONAL ? TONAL_BACKGROUND : 0xFEF7FF;
        int color = variant == FILLED ? ICON_ON_FILLED : ICON;
        if (variant == STANDARD) {
            Canvas.fillRoundRect(absX, absY, width, height, width / 2, 0xCAC4D0);
            Canvas.fillRoundRect(absX + 1, absY + 1, width - 2, height - 2, (width - 2) / 2, 0xFEF7FF);
        } else {
            Canvas.fillRoundRect(absX, absY, width, height, width / 2, background);
        }
        if (down) Canvas.fillRoundRect(absX + 2, absY + 2, width - 4, height - 4, (width - 4) / 2, 0xE8DEF8);
        drawIcon(color);
    }

    private void drawIcon(int color) {
        int cx = absX + width / 2;
        int cy = absY + height / 2;
        int s = width / 3;   // half length of the icon strokes
        int t = 2;           // stroke thickness
        if ("plus".equals(icon)) {
            Canvas.fillRect(cx - s, cy - t / 2, 2 * s, t, color);
            Canvas.fillRect(cx - t / 2, cy - s, t, 2 * s, color);
        } else if ("minus".equals(icon)) {
            Canvas.fillRect(cx - s, cy - t / 2, 2 * s, t, color);
        } else if ("menu".equals(icon)) {
            Canvas.fillRect(cx - s, cy - s / 2 - t, 2 * s, t, color);
            Canvas.fillRect(cx - s, cy - t / 2, 2 * s, t, color);
            Canvas.fillRect(cx - s, cy + s / 2, 2 * s, t, color);
        } else if ("check".equals(icon)) {
            // Two strokes meeting at the bottom point: a short one down-right, a long one up-right.
            stroke(cx - s, cy, cx - s / 3, cy + s / 2 + 1, t, color);
            stroke(cx - s / 3, cy + s / 2 + 1, cx + s * 3 / 4, cy - s * 3 / 4, t, color);
        } else if ("close".equals(icon)) {
            // Both diagonals are centred on (cx, cy): a stroke of t pixels starts t/2 before its point.
            for (int i = -s; i <= s; i++) {
                Canvas.fillRect(cx - t / 2 + i, cy - t / 2 + i, t, t, color);
                Canvas.fillRect(cx - t / 2 + i, cy - t / 2 - i, t, t, color);
            }
        } else if ("search".equals(icon)) {
            int r = s - 1;
            Canvas.fillRoundRect(cx - r, cy - r, 2 * r, 2 * r, r, color);
            Canvas.fillRoundRect(cx - r + t, cy - r + t, 2 * r - 2 * t, 2 * r - 2 * t, r - t, variant == FILLED ? FILLED_BACKGROUND : 0xFEF7FF);
            Canvas.fillRect(cx + r - 1, cy + r - 1, t + 2, t + 2, color);
        }
    }

    // A straight stroke of t pixels between two points, drawn as squares along the line.
    private static void stroke(int x0, int y0, int x1, int y1, int t, int color) {
        int steps = Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0));
        for (int i = 0; i <= steps; i++) {
            int px = steps == 0 ? x0 : x0 + (x1 - x0) * i / steps;
            int py = steps == 0 ? y0 : y0 + (y1 - y0) * i / steps;
            Canvas.fillRect(px - t / 2, py - t / 2, t, t, color);
        }
    }

    @Override
    protected void press(int px, int py) {
        down = true;
    }

    @Override
    protected void release(int px, int py) {
        boolean tapped = down && containsLastPaint(px, py);
        down = false;
        if (tapped && onClick != null) onClick.run();
    }
}
