// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// From TinyJVM (lib/java/tinyjvm/gui).
package tinyjvm.gui;

import java.util.ArrayList;

// A widget that holds other widgets. Children are positioned relative to the container, and drawn
// in the order they were added (the last one on top).
public class Container extends Widget {
    private final ArrayList<Widget> children = new ArrayList<Widget>();
    protected int background = 0xFEF7FF;

    public Container(int x, int y, int width, int height) {
        super(x, y, width, height);
    }

    public void add(Widget child) {
        children.add(child);
    }

    public void setBackground(int rgb) {
        background = rgb;
    }

    @Override
    protected void paint(int ox, int oy) {
        absX = ox + x;
        absY = oy + y;
        for (int i = 0; i < children.size(); i++) {
            Widget child = children.get(i);
            if (child.visible) child.paint(absX, absY);
        }
    }

    @Override
    Widget hit(int ox, int oy, int px, int py) {
        if (!visible) return null;
        int ax = ox + x;
        int ay = oy + y;
        for (int i = children.size() - 1; i >= 0; i--) {
            Widget hit = children.get(i).hit(ax, ay, px, py);
            if (hit != null) return hit;
        }
        return px >= ax && py >= ay && px < ax + width && py < ay + height ? this : null;
    }
}
