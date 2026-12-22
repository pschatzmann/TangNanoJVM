// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// From TinyJVM (lib/java/tinyjvm/gui).
package tinyjvm.gui;

import java.util.ArrayList;

// The bottom navigation bar: destinations, each a label with a pill behind the selected one. The
// listener gets the index of the new destination. (The icon is a name, drawn as its label here.)
public class NavigationBar extends Widget {
    public interface Listener {
        void changed(int index);
    }

    private static final int PILL = 0xE8DEF8;
    private static final int ON_SURFACE = 0x1D1B20;
    private static final int VARIANT = 0x49454F;

    private final ArrayList<String> labels = new ArrayList<String>();
    private int selected;
    private Listener listener;
    private int downIndex = -1;

    public NavigationBar(int x, int y, int width, int height) {
        super(x, y, width, height);
    }

    public void addDestination(String label) {
        labels.add(label);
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

    private int slotWidth() {
        return labels.isEmpty() ? width : width / labels.size();
    }

    @Override
    protected void paint(int ox, int oy) {
        absX = ox + x;
        absY = oy + y;
        Canvas.fillRect(absX, absY, width, height, 0xF3EDF7);
        int n = labels.size();
        if (n == 0) return;
        int sw = slotWidth();
        for (int i = 0; i < n; i++) {
            String label = labels.get(i);
            int lw = Canvas.textWidth(Canvas.BODY, label);
            int sx = absX + i * sw;
            if (i == selected) {
                Canvas.fillRoundRect(sx + (sw - 56) / 2, absY + 4, 56, 28, 14, PILL);
            }
            Canvas.text(Canvas.BODY, label, sx + (sw - lw) / 2, absY + height - 22,
                    i == selected ? ON_SURFACE : VARIANT);
        }
    }

    private int indexAt(int px) {
        int i = (px - absX) / slotWidth();
        return i >= 0 && i < labels.size() ? i : -1;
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
