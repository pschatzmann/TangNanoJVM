// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// From TinyJVM (lib/java/tinyjvm/gui).
package tinyjvm.gui;

// A thin line.
public class Divider extends Widget {
    private static final int COLOR = 0xCAC4D0;

    public Divider(int x, int y, int width) {
        super(x, y, width, 1);
    }

    @Override
    protected void paint(int ox, int oy) {
        absX = ox + x;
        absY = oy + y;
        Canvas.fillRect(absX, absY, width, 1, COLOR);
    }
}
