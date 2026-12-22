// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// From TinyJVM (lib/java/tinyjvm/gui).
package tinyjvm.gui;

// A message across the top of a screen, with actions: buttons added with add(), laid out by the
// caller.
public class Banner extends Container {
    private static final int BACKGROUND = 0xE8DEF8;
    private static final int ON_SURFACE = 0x1D1B20;

    private final String message;

    public Banner(int x, int y, int width, int height, String message) {
        super(x, y, width, height);
        this.message = message;
    }

    @Override
    protected void paint(int ox, int oy) {
        absX = ox + x;
        absY = oy + y;
        Canvas.fillRect(absX, absY, width, height, BACKGROUND);
        Canvas.text(Canvas.BODY, message, absX + 16, absY + 10, ON_SURFACE);
        super.paint(ox, oy);
    }
}
