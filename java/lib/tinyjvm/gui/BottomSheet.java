// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// From TinyJVM (lib/java/tinyjvm/gui).
package tinyjvm.gui;

// A sheet that slides up from the bottom: a panel with a title, over a scrim. A tap on the scrim hides it
// and calls the scrim handler. Its items are children added with add().
public class BottomSheet extends Container {
    private static final int SURFACE = 0xF3EDF7;
    private static final int HANDLE = 0x79747E;
    private static final int ON_SURFACE = 0x1D1B20;

    private final String title;
    private Runnable onScrim;

    public BottomSheet(int x, int y, int width, int height, String title) {
        super(x, y, width, height);
        this.title = title;
        this.visible = false;
    }

    public void show() {
        visible = true;
    }

    public void setOnScrim(Runnable handler) {
        onScrim = handler;
    }

    @Override
    protected void paint(int ox, int oy) {
        absX = ox + x;
        absY = oy + y;
        Canvas.fillRoundRect(absX, absY, width, height + 16, 28, SURFACE);
        Canvas.fillRect(absX + width / 2 - 16, absY + 8, 32, 4, HANDLE);
        Canvas.text(Canvas.TITLE, title, absX + 24, absY + 20, ON_SURFACE);
        super.paint(ox, oy);
    }

    @Override
    Widget hit(int ox, int oy, int px, int py) {
        if (!visible) return null;
        Widget child = super.hit(ox, oy, px, py);
        if (child != null && child != this) return child;
        return this;
    }

    @Override
    protected void release(int px, int py) {
        if (!containsLastPaint(px, py)) {
            visible = false;
            if (onScrim != null) onScrim.run();
        }
    }
}
