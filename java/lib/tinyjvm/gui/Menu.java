// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// From TinyJVM (lib/java/tinyjvm/gui).
package tinyjvm.gui;

import java.util.ArrayList;

// A popup menu: a card with items; a tap on an item calls its handler and hides the menu. A tap on the
// scrim (outside the menu) calls the scrim handler. An item can have an icon at its right end. An action
// (addAction) is an item that leaves the menu open, for a command that changes the menu itself.
public class Menu extends Container {
    public interface Item {
        void run();
    }

    // An icon drawn at the right end of an item.
    public interface Icon {
        // Draws the icon with its right edge at `right`, centered on `centerY` (absolute coordinates).
        void paint(int right, int centerY, int color);
    }

    static final int SURFACE = 0xF3EDF7;   // also the background of the icons
    private static final int ON_SURFACE = 0x1D1B20;
    private static final int ROW = 40;
    private static final int ICON_SPACE = 44;   // the room of an icon at the right end of an item

    private final ArrayList<String> labels = new ArrayList<String>();
    private final ArrayList<Item> items = new ArrayList<Item>();
    private final ArrayList<Icon> icons = new ArrayList<Icon>();
    private final ArrayList<Boolean> keepOpen = new ArrayList<Boolean>();
    private Runnable onScrim;
    private int downRow = -1;

    public Menu(int x, int y, int width) {
        super(x, y, width, 0);
        this.visible = false;
    }

    public void addItem(String label, Item item) {
        addItem(label, null, item);
    }

    // An item with an icon at its right end (null: none).
    public void addItem(String label, Icon icon, Item item) {
        add(label, icon, item, false);
    }

    // An item that does not close the menu when it is tapped.
    public void addAction(String label, Icon icon, Item item) {
        add(label, icon, item, true);
    }

    private void add(String label, Icon icon, Item item, boolean stays) {
        labels.add(label);
        icons.add(icon);
        items.add(item);
        keepOpen.add(Boolean.valueOf(stays));
        this.height = labels.size() * ROW + 8;
    }

    // Removes all items, so that the menu can be filled again.
    public void clear() {
        labels.clear();
        icons.clear();
        keepOpen.clear();
        items.clear();
        this.height = 8;
    }

    public void setOnScrim(Runnable handler) {
        onScrim = handler;
    }

    public void show() {
        visible = true;
    }

    @Override
    protected void paint(int ox, int oy) {
        absX = ox + x;
        absY = oy + y;
        Canvas.fillRoundRect(absX, absY, width, height, 12, SURFACE);
        for (int i = 0; i < labels.size(); i++) {
            Icon icon = icons.get(i);
            String label = icon == null ? labels.get(i) : cut(labels.get(i), width - 32 - ICON_SPACE);
            Canvas.text(Canvas.BODY, label, absX + 16, absY + 8 + i * ROW + 10, ON_SURFACE);
            if (icon != null) icon.paint(absX + width - 16, absY + 8 + i * ROW + ROW / 2, ON_SURFACE);
        }
    }

    @Override
    Widget hit(int ox, int oy, int px, int py) {
        return visible ? this : null;  // the menu takes every touch: an item or the scrim
    }

    @Override
    protected void press(int px, int py) {
        downRow = rowAt(py);
    }

    @Override
    protected void release(int px, int py) {
        if (!containsLastPaint(px, py)) {
            visible = false;
            if (onScrim != null) onScrim.run();
            return;
        }
        int row = rowAt(py);
        if (row >= 0 && row == downRow) {
            if (!keepOpen.get(row).booleanValue()) visible = false;
            items.get(row).run();
        }
        downRow = -1;
    }

    // `text` cut at the end so that it fits `max` pixels.
    private static String cut(String text, int max) {
        if (Canvas.textWidth(Canvas.BODY, text) <= max) return text;
        int end = text.length();
        while (end > 1 && Canvas.textWidth(Canvas.BODY, text.substring(0, end) + "...") > max) end--;
        return text.substring(0, end) + "...";
    }

    private int rowAt(int py) {
        int row = (py - absY - 8) / ROW;
        return row >= 0 && row < labels.size() ? row : -1;
    }
}
