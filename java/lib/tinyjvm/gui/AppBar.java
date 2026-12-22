// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// From TinyJVM (lib/java/tinyjvm/gui).
package tinyjvm.gui;

// The top app bar with a title.
public class AppBar extends Widget {
    private static final int BACKGROUND = 0xFEF7FF;
    private static final int ON_SURFACE = 0x1D1B20;

    private String title;

    public AppBar(int x, int y, int width, int height, String title) {
        super(x, y, width, height);
        this.title = title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    @Override
    protected void paint(int ox, int oy) {
        absX = ox + x;
        absY = oy + y;
        Canvas.fillRect(absX, absY, width, height, BACKGROUND);
        Canvas.text(Canvas.TITLE, title, absX + 16, absY + (height - Canvas.textHeight(Canvas.TITLE)) / 2, ON_SURFACE);
    }
}
