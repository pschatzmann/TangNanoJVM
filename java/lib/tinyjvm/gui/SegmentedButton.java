// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// From TinyJVM (lib/java/tinyjvm/gui).
package tinyjvm.gui;

import java.util.ArrayList;

// A row of connected segments; one is selected. The listener gets the index of the new selection.
public class SegmentedButton extends Widget {
    public interface Listener {
        void changed(int index);
    }

    private static final int OUTLINE = 0x79747E;
    private static final int SELECTED = 0xE8DEF8;
    private static final int ON_SURFACE = 0x1D1B20;
    private static final int SURFACE = 0xFEF7FF;

    private final ArrayList<String> segments = new ArrayList<String>();
    private int selected = -1;
    private Listener listener;
    private int downIndex = -1;

    public SegmentedButton(int x, int y, int width, int height) {
        super(x, y, width, height);
    }

    public void addSegment(String label) {
        segments.add(label);
    }

    public int selected() {
        return selected;
    }

    public void setSelected(int index) {
        selected = index;
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    @Override
    protected void paint(int ox, int oy) {
        absX = ox + x;
        absY = oy + y;
        int n = segments.size();
        if (n == 0) return;
        int radius = height / 2;
        // The outline, and inside it the background of the segments: both round at the ends.
        Canvas.fillRoundRect(absX, absY, width, height, radius, OUTLINE);
        Canvas.fillRoundRect(absX + 1, absY + 1, width - 2, height - 2, radius - 1, SURFACE);
        if (selected >= 0 && selected < n) {
            // The inner shape, clipped to the selected segment: the end segments keep the round corners.
            Canvas.clip(left(selected), absY, left(selected + 1) - left(selected), height);
            Canvas.fillRoundRect(absX + 1, absY + 1, width - 2, height - 2, radius - 1, SELECTED);
            Canvas.unclip();
        }
        int ty = absY + (height - Canvas.textHeight(Canvas.BODY)) / 2;
        for (int i = 0; i < n; i++) {
            int sx = left(i);
            int sw = left(i + 1) - sx;
            if (i > 0) Canvas.fillRect(sx, absY + 1, 1, height - 2, OUTLINE);   // the divider
            String label = segments.get(i);
            Canvas.text(Canvas.BODY, label, sx + (sw - Canvas.textWidth(Canvas.BODY, label)) / 2, ty, ON_SURFACE);
        }
    }

    // The absolute x of the left edge of segment i (i == the number of segments: the right edge of the widget).
    private int left(int i) {
        return absX + i * width / segments.size();
    }

    private int indexAt(int px) {
        if (segments.isEmpty()) return -1;
        int i = (px - absX) * segments.size() / width;
        return px >= absX && i < segments.size() ? i : -1;
    }

    @Override
    protected void press(int px, int py) {
        downIndex = indexAt(px);
    }

    @Override
    protected void release(int px, int py) {
        int i = indexAt(px);
        if (downIndex >= 0 && i == downIndex && containsLastPaint(px, py) && i != selected) {
            selected = i;
            if (listener != null) listener.changed(i);
        }
        downIndex = -1;
    }
}
