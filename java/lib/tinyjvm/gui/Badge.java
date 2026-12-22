// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// From TinyJVM (lib/java/tinyjvm/gui).
package tinyjvm.gui;

// A small red label with a count or a short text.
public class Badge extends Widget {
    private static final int BACKGROUND = 0xB3261E;
    private static final int ON_ERROR = 0xFFFFFF;

    private String text;

    public Badge(int x, int y, String text) {
        super(x, y, 0, 16);
        this.text = text;
        this.width = Canvas.textWidth(Canvas.BODY, text) + 12;
    }

    public void setText(String text) {
        this.text = text;
        this.width = Canvas.textWidth(Canvas.BODY, text) + 12;
    }

    @Override
    protected void paint(int ox, int oy) {
        absX = ox + x;
        absY = oy + y;
        Canvas.fillRoundRect(absX, absY, width, height, height / 2, BACKGROUND);
        Canvas.text(Canvas.BODY, text, absX + 6, absY + 1, ON_ERROR);
    }
}
