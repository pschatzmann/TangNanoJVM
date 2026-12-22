// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// From TinyJVM (lib/java/tinyjvm/gui).
package tinyjvm.gui;

// The "refresh" icon of a menu item: a ring with a gap at the top right and an arrowhead at the end of the gap.
public class RefreshIcon implements Menu.Icon {
    private static final int SIZE = 16;

    @Override
    public void paint(int right, int centerY, int color) {
        int x = right - SIZE;
        int y = centerY - SIZE / 2;
        Canvas.fillRoundRect(x, y, SIZE, SIZE, SIZE / 2, color);
        Canvas.fillRoundRect(x + 2, y + 2, SIZE - 4, SIZE - 4, (SIZE - 4) / 2, Menu.SURFACE);
        // the gap, at the top right of the ring
        Canvas.fillRect(x + SIZE / 2 + 1, y, SIZE / 2, SIZE / 2 - 1, Menu.SURFACE);
        // the arrowhead, pointing to the right at the end of the ring
        int ax = x + SIZE / 2 - 1;
        Canvas.fillRect(ax, y - 2, 2, 7, color);
        Canvas.fillRect(ax + 2, y - 1, 2, 5, color);
        Canvas.fillRect(ax + 4, y, 2, 3, color);
    }
}
