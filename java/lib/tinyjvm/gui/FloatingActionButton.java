// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// From TinyJVM (lib/java/tinyjvm/gui).
package tinyjvm.gui;

// The floating action button: a round, raised button with a label.
public class FloatingActionButton extends Widget {
    private static final int PRIMARY = 0xEADDFF;
    private static final int ON_PRIMARY = 0x21005D;
    private static final int SHADOW = 0xB0A8BC;

    private final String label;
    private Runnable onClick;
    private boolean down;

    public FloatingActionButton(int x, int y, int width, int height, String label) {
        super(x, y, width, height);
        this.label = label;
    }

    public void setOnClick(Runnable handler) {
        onClick = handler;
    }

    @Override
    protected void paint(int ox, int oy) {
        absX = ox + x;
        absY = oy + y;
        Canvas.fillRoundRect(absX + 2, absY + 3, width, height, height / 2, SHADOW);
        Canvas.fillRoundRect(absX, absY, width, height, height / 2, PRIMARY);
        int tx = absX + (width - Canvas.textWidth(Canvas.BODY, label)) / 2;
        Canvas.text(Canvas.BODY, label, tx, absY + (height - Canvas.textHeight(Canvas.BODY)) / 2, ON_PRIMARY);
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
