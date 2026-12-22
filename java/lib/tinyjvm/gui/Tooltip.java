// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// From TinyJVM (lib/java/tinyjvm/gui).
package tinyjvm.gui;

// A short text shown next to an element for a moment: showFor() gives the bounds of the element and
// the time it stays. It is drawn above the element, or below it when there is no room above.
public class Tooltip extends Widget {
    private static final int BACKGROUND = 0x322F35;
    private static final int ON_INVERSE = 0xF5EFF7;

    private String text = "";
    private long until;
    private int anchorX;
    private int anchorY;
    private int anchorW;
    private int anchorH;

    public Tooltip() {
        super(0, 0, 0, 0);
        this.visible = false;
    }

    public void showFor(int x, int y, int w, int h, String text, int durationMillis) {
        this.anchorX = x;
        this.anchorY = y;
        this.anchorW = w;
        this.anchorH = h;
        this.text = text;
        this.until = System.currentTimeMillis() + durationMillis;
        this.visible = true;
    }

    @Override
    protected void paint(int ox, int oy) {
        if (System.currentTimeMillis() > until) {
            visible = false;
            return;
        }
        int tw = Canvas.textWidth(Canvas.BODY, text) + 16;
        int th = Canvas.textHeight(Canvas.BODY) + 8;
        int tx = Math.max(0, Math.min(Canvas.width() - tw, anchorX + anchorW / 2 - tw / 2));
        int ty = anchorY - th - 4 >= 0 ? anchorY - th - 4 : anchorY + anchorH + 4;
        absX = tx;
        absY = ty;
        Canvas.fillRoundRect(tx, ty, tw, th, 6, BACKGROUND);
        Canvas.text(Canvas.BODY, text, tx + 8, ty + 4, ON_INVERSE);
    }
}
