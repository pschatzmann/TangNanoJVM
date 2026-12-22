// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// From TinyJVM (lib/java/tinyjvm/gui).
package tinyjvm.gui;

import java.util.ArrayList;

// A horizontal row of items (children added with add()) that scrolls by a drag; the listener gets the index of
// the item nearest the start of the view after a drag. The items are laid out by the carousel.
public class Carousel extends Container {
    public interface Listener {
        void changed(int index);
    }

    private final int itemWidth;
    private final int gap;
    private int offset;
    private int dragStart;
    private int dragOffset;
    private Listener listener;
    private final ArrayList<Widget> items = new ArrayList<Widget>();

    public Carousel(int x, int y, int width, int height, int itemWidth, int gap) {
        super(x, y, width, height);
        this.itemWidth = itemWidth;
        this.gap = gap;
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    @Override
    public void add(Widget child) {
        items.add(child);
        super.add(child);
        place();
    }

    private void place() {
        for (int i = 0; i < items.size(); i++) {
            items.get(i).setBounds(i * (itemWidth + gap) - offset, 0, itemWidth, height);
        }
    }

    @Override
    protected void paint(int ox, int oy) {
        absX = ox + x;
        absY = oy + y;
        Canvas.clip(absX, absY, width, height);
        super.paint(ox, oy);
        Canvas.unclip();
    }

    @Override
    protected void press(int px, int py) {
        dragStart = px;
        dragOffset = offset;
    }

    @Override
    protected void drag(int px, int py) {
        int max = Math.max(0, items.size() * (itemWidth + gap) - gap - width);
        offset = Math.max(0, Math.min(max, dragOffset - (px - dragStart)));
        place();
    }

    @Override
    protected void release(int px, int py) {
        int index = (offset + itemWidth / 2) / (itemWidth + gap);
        int snapped = index * (itemWidth + gap);
        offset = snapped;
        place();
        if (listener != null) listener.changed(index);
    }
}
