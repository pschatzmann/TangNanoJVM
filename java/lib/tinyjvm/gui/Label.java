// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// From TinyJVM (lib/java/tinyjvm/gui).
package tinyjvm.gui;

// A line of text in one of the fonts of Canvas.
public class Label extends Widget {
    private static final int ON_SURFACE = 0x1D1B20;

    private String text;
    private final int font;

    public Label(String text, int font, int x, int y, int width, int height) {
        super(x, y, width, height);
        this.text = text;
        this.font = font;
    }

    public void setText(String text) {
        this.text = text;
    }

    @Override
    protected void paint(int ox, int oy) {
        absX = ox + x;
        absY = oy + y;
        Canvas.text(font, text, absX, absY, ON_SURFACE);
    }
}
