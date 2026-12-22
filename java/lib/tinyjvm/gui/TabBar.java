// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// From TinyJVM (lib/java/tinyjvm/gui).
package tinyjvm.gui;

import java.util.ArrayList;

// A row of tabs with an indicator under the selected one. The listener gets the index of the tab.
public class TabBar extends Widget {
    public interface Listener {
        void changed(int index);
    }

    private static final int ON_SURFACE = 0x1D1B20;
    private static final int VARIANT = 0x49454F;
    private static final int INDICATOR = 0x6750A4;

    private final ArrayList<String> tabs = new ArrayList<String>();
    private int selected;
    private Listener listener;

    public TabBar(int x, int y, int width, int height) {
        super(x, y, width, height);
    }

    public void addTab(String label) {
        tabs.add(label);
    }

    public int selected() {
        return selected;
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    private int tabWidth() {
        return tabs.isEmpty() ? width : width / tabs.size();
    }

    @Override
    protected void paint(int ox, int oy) {
        absX = ox + x;
        absY = oy + y;
        int n = tabs.size();
        if (n == 0) return;
        int tw = tabWidth();
        for (int i = 0; i < n; i++) {
            String label = tabs.get(i);
            int tx = absX + i * tw + (tw - Canvas.textWidth(Canvas.BODY, label)) / 2;
            int ty = absY + (height - Canvas.textHeight(Canvas.BODY)) / 2 - 2;
            Canvas.text(Canvas.BODY, label, tx, ty, i == selected ? ON_SURFACE : VARIANT);
        }
        Canvas.fillRect(absX + selected * tw, absY + height - 3, tw, 3, INDICATOR);
    }

    private int indexAt(int px) {
        int i = (px - absX) / tabWidth();
        return i >= 0 && i < tabs.size() ? i : -1;
    }

    @Override
    protected void release(int px, int py) {
        int i = indexAt(px);
        if (i >= 0 && containsLastPaint(px, py) && i != selected) {
            selected = i;
            if (listener != null) listener.changed(i);
        }
    }

    @Override
    protected void press(int px, int py) {
    }
}
