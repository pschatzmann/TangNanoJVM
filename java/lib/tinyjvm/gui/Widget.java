// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// From TinyJVM (lib/java/tinyjvm/gui).
package tinyjvm.gui;

// The base of the widgets. A widget has a rectangle in the coordinates of its parent; paint() draws
// it at the absolute origin (ox, oy) of the parent. A press and a release are routed by Gui to the
// widget under the touch.
public abstract class Widget {
    protected int x;
    protected int y;
    protected int width;
    protected int height;
    protected boolean visible = true;

    // Absolute position of the last paint, for the hit test of a release.
    protected int absX;
    protected int absY;

    protected Widget(int x, int y, int width, int height) {
        this.x = x;
        this.y = y;
        this.width = width;
        this.height = height;
    }

    public void setBounds(int x, int y, int width, int height) {
        this.x = x;
        this.y = y;
        this.width = width;
        this.height = height;
    }

    public int getX() {
        return x;
    }

    public int getY() {
        return y;
    }

    public void setVisible(boolean visible) {
        this.visible = visible;
    }

    public boolean isVisible() {
        return visible;
    }

    // Draws the widget; (ox, oy) is the absolute origin of its parent.
    protected abstract void paint(int ox, int oy);

    // The widget under the point (absolute coordinates), or null.
    Widget hit(int ox, int oy, int px, int py) {
        if (!visible) return null;
        int ax = ox + x;
        int ay = oy + y;
        if (px < ax || py < ay || px >= ax + width || py >= ay + height) return null;
        return this;
    }

    // A touch started on this widget (absolute coordinates).
    protected void press(int px, int py) {
    }

    // The touch moved while it is held on this widget (absolute coordinates).
    protected void drag(int px, int py) {
    }

    // The touch ended (absolute coordinates); the widget is the one that was pressed.
    protected void release(int px, int py) {
    }

    // Whether a point (absolute) lies on the widget as it was last painted.
    protected boolean containsLastPaint(int px, int py) {
        return px >= absX && py >= absY && px < absX + width && py < absY + height;
    }
}
