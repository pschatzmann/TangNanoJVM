// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// From TinyJVM (lib/java/tinyjvm/gui).
package tinyjvm.gui;

// A filled button with a text. The click handler runs when the touch ends on the button.
public class Button extends Widget {
    private static final int PRIMARY = 0x6750A4;
    private static final int PRIMARY_PRESSED = 0x4F378B;
    private static final int ON_PRIMARY = 0xFFFFFF;

    private String label;
    private Runnable onClick;
    private boolean down;

    public Button(String label, int x, int y, int width, int height) {
        super(x, y, width, height);
        this.label = label;
    }

    public void setOnClick(Runnable handler) {
        onClick = handler;
    }

    public void setLabel(String label) {
        this.label = label;
    }

    @Override
    protected void paint(int ox, int oy) {
        absX = ox + x;
        absY = oy + y;
        Canvas.fillRoundRect(absX, absY, width, height, height / 2, down ? PRIMARY_PRESSED : PRIMARY);
        int tx = absX + (width - Canvas.textWidth(Canvas.BODY, label)) / 2;
        int ty = absY + (height - Canvas.textHeight(Canvas.BODY)) / 2;
        Canvas.text(Canvas.BODY, label, tx, ty, ON_PRIMARY);
    }

    @Override
    protected void press(int px, int py) {
        down = true;
    }

    @Override
    protected void release(int px, int py) {
        boolean clicked = down && containsLastPaint(px, py);
        down = false;
        if (clicked && onClick != null) onClick.run();
    }
}
