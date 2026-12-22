// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// From TinyJVM (lib/java/tinyjvm/gui).
package tinyjvm.gui;

// A card for a picture: a colored area (the picture is a fill color here) with a caption under it.
// A tap calls the click handler.
public class MediaCard extends Widget {
    private static final int SURFACE = 0xF3EDF7;
    private static final int ON_SURFACE = 0x1D1B20;

    private final String caption;
    private int picture;
    private Runnable onClick;
    private boolean down;

    public MediaCard(int x, int y, int width, int height, String caption, int picture) {
        super(x, y, width, height);
        this.caption = caption;
        this.picture = picture;
    }

    public void setOnClick(Runnable handler) {
        onClick = handler;
    }

    @Override
    protected void paint(int ox, int oy) {
        absX = ox + x;
        absY = oy + y;
        Canvas.fillRoundRect(absX, absY, width, height, 12, SURFACE);
        int pictureH = height * 3 / 4;
        Canvas.fillRoundRect(absX + 6, absY + 6, width - 12, pictureH - 6, 8, picture);
        Canvas.text(Canvas.BODY, caption, absX + 10, absY + pictureH + 4, ON_SURFACE);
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
