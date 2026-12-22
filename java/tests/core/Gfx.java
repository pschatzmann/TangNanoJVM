// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
import tinyjvm.Video;
import tinyjvm.gui.Canvas;

/**
 * Drawing through the blitter: tinyjvm.gui.Canvas (viewport, fills, round
 * rectangles, clipping, text in the three fonts with kerning and Latin-1)
 * and tinyjvm.Video directly. The testbench compares a hash of the frame
 * buffer with the host's emulation of the blitter.
 */
// FB_CHECK
// MAX_CYCLES: 80000000
public class Gfx {
    public static void main(String[] args) {
        Canvas.setInputPin(-1);
        Canvas.open();
        Canvas.clear(0xFEF7FF);
        Canvas.fillRect(10, 10, 100, 40, 0x6750A4);
        Canvas.fillRoundRect(20, 60, 200, 48, 24, 0xE8DEF8);
        Canvas.fillRoundRect(5, 120, 31, 17, 6, 0x00FF00);
        Canvas.text(Canvas.BODY, "Hello, TangNano!", 16, 16, 0xFFFFFF);
        Canvas.text(Canvas.TITLE, "AVATAR Wolke 7 \u00e4\u00f6\u00fc \u20ac", 28, 72, 0x1D192B);
        Canvas.text(Canvas.HEADLINE, "Wg", 10, 150, 0x000000);
        Canvas.clip(100, 200, 60, 30);
        Canvas.fillRect(80, 190, 100, 100, 0xFF0000);
        Canvas.text(Canvas.TITLE, "clipped text", 90, 205, 0x0000FF);
        Canvas.unclip();
        Canvas.text(Canvas.BODY, "outside the viewport is not drawn", 150, 300, 0);
        System.out.println("widths " + Canvas.textWidth(Canvas.BODY, "Hello, TangNano!") + " "
                + Canvas.textWidth(Canvas.TITLE, "AVATAR") + " " + Canvas.textWidth(Canvas.HEADLINE, "Wg"));
        System.out.println("heights " + Canvas.textHeight(Canvas.BODY) + " " + Canvas.textHeight(Canvas.TITLE)
                + " " + Canvas.textHeight(Canvas.HEADLINE));

        // whole screen, outside the viewport
        Video.fill(0, 0, 640, 8, Video.rgb(0x112233));
        Video.clip(600, 400, 640, 480);
        Video.fill(590, 390, 100, 100, Video.rgb(0x445566));
        Video.unclip();
        System.out.println("done");
    }
}
