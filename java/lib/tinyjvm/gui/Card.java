// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// From TinyJVM (lib/java/tinyjvm/gui).
package tinyjvm.gui;

// A card: a rounded surface with a title and a text.
public class Card extends Widget {
    private static final int SURFACE = 0xF3EDF7;
    private static final int ON_SURFACE = 0x1D1B20;
    private static final int VARIANT = 0x49454F;

    private final String title;
    private final String body;

    public Card(int x, int y, int width, int height, String title, String body) {
        super(x, y, width, height);
        this.title = title;
        this.body = body;
    }

    @Override
    protected void paint(int ox, int oy) {
        absX = ox + x;
        absY = oy + y;
        Canvas.fillRoundRect(absX, absY, width, height, 12, SURFACE);
        Canvas.text(Canvas.TITLE, title, absX + 12, absY + 10, ON_SURFACE);
        Canvas.text(Canvas.BODY, body, absX + 12, absY + 10 + Canvas.textHeight(Canvas.TITLE) + 4, VARIANT);
    }
}
