// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// From TinyJVM (lib/java/tinyjvm/gui).
package tinyjvm.gui;

// A compact element with a label. A tap calls the click handler; a selectable chip also toggles.
public class Chip extends Widget {
    private static final int OUTLINE = 0x79747E;
    private static final int SELECTED = 0xE8DEF8;
    private static final int ON_SURFACE = 0x1D1B20;

    private final String label;
    private final boolean selectable;
    private boolean selected;
    private Runnable onClick;
    private boolean down;

    public Chip(int x, int y, String label, boolean selectable, boolean selected) {
        super(x, y, Canvas.textWidth(Canvas.BODY, label) + 24, 28);
        this.label = label;
        this.selectable = selectable;
        this.selected = selected;
    }

    public boolean isSelected() {
        return selected;
    }

    public void setOnClick(Runnable handler) {
        onClick = handler;
    }

    @Override
    protected void paint(int ox, int oy) {
        absX = ox + x;
        absY = oy + y;
        Canvas.fillRoundRect(absX, absY, width, height, height / 2, OUTLINE);
        Canvas.fillRoundRect(absX + 1, absY + 1, width - 2, height - 2, (height - 2) / 2, selected ? SELECTED : 0xFEF7FF);
        Canvas.text(Canvas.BODY, label, absX + 12, absY + (height - Canvas.textHeight(Canvas.BODY)) / 2, ON_SURFACE);
    }

    @Override
    protected void press(int px, int py) {
        down = true;
    }

    @Override
    protected void release(int px, int py) {
        boolean tapped = down && containsLastPaint(px, py);
        down = false;
        if (!tapped) return;
        if (selectable) selected = !selected;
        if (onClick != null) onClick.run();
    }
}
