// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// From TinyJVM (lib/java/tinyjvm/gui).
package tinyjvm.gui;

// A row of a list: a title and an optional supporting text. A tap calls the click handler.
public class ListItem extends Widget {
    private static final int ON_SURFACE = 0x1D1B20;
    private static final int VARIANT = 0x49454F;

    private final String title;
    private String supporting;
    private Runnable onClick;
    private boolean down;

    public ListItem(int x, int y, int width, int height, String title) {
        super(x, y, width, height);
        this.title = title;
    }

    public void setSupportingText(String text) {
        this.supporting = text;
    }

    public void setOnClick(Runnable handler) {
        onClick = handler;
    }

    @Override
    protected void paint(int ox, int oy) {
        absX = ox + x;
        absY = oy + y;
        if (down) Canvas.fillRoundRect(absX, absY, width, height, 8, 0xE8DEF8);
        int titleY = supporting == null ? absY + (height - Canvas.textHeight(Canvas.BODY)) / 2 : absY + 6;
        Canvas.text(Canvas.BODY, title, absX + 16, titleY, ON_SURFACE);
        if (supporting != null) {
            Canvas.text(Canvas.BODY, supporting, absX + 16, titleY + Canvas.textHeight(Canvas.BODY) + 2, VARIANT);
        }
    }

    @Override
    protected void press(int px, int py) {
        down = true;
    }

    @Override
    protected void release(int px, int py) {
        boolean tapped = down && containsLastPaint(px, py);
        down = false;
        if (tapped && onClick != null) onClick.run();
    }
}
