// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// From TinyJVM (lib/java/tinyjvm/gui).
package tinyjvm.gui;

// A side drawer: a panel from the left edge over a scrim. A tap on the scrim hides it and calls the scrim
// handler. Its items are children added with add().
public class Drawer extends Container {
    private static final int SURFACE = 0xF3EDF7;

    private Runnable onScrim;

    public Drawer(int x, int y, int width, int height) {
        super(x, y, width, height);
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
        Canvas.fillRect(absX, absY, width, height, SURFACE);
        super.paint(ox, oy);
    }

    @Override
    Widget hit(int ox, int oy, int px, int py) {
        if (!visible) return null;
        Widget child = super.hit(ox, oy, px, py);
        if (child != null && child != this) return child;
        return this;  // the drawer takes every touch: a child, or the scrim
    }

    @Override
    protected void release(int px, int py) {
        if (!containsLastPaint(px, py)) {
            visible = false;
            if (onScrim != null) onScrim.run();
        }
    }
}
