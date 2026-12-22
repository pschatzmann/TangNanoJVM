// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// From TinyJVM (lib/java/tinyjvm/gui).
package tinyjvm.gui;

// A short message at the bottom of the screen, with an optional action. It shows until its action is
// tapped or it is dismissed (a tap on the message).
public class Snackbar extends Widget {
    private static final int BACKGROUND = 0x322F35;
    private static final int ON_INVERSE = 0xF5EFF7;
    private static final int ACTION = 0xD0BCFF;

    private String message;
    private String action;
    private Runnable onAction;
    private boolean down;

    public Snackbar(int x, int y, int width, int height) {
        super(x, y, width, height);
        this.visible = false;
    }

    // Shows the message; action may be null.
    public void show(String message, String action) {
        this.message = message;
        this.action = action;
        this.visible = true;
    }

    public void setOnAction(Runnable handler) {
        onAction = handler;
    }

    @Override
    protected void paint(int ox, int oy) {
        absX = ox + x;
        absY = oy + y;
        Canvas.fillRoundRect(absX + 8, absY, width - 16, height, 8, BACKGROUND);
        int ty = absY + (height - Canvas.textHeight(Canvas.BODY)) / 2;
        Canvas.text(Canvas.BODY, message, absX + 20, ty, ON_INVERSE);
        if (action != null) {
            int aw = Canvas.textWidth(Canvas.BODY, action);
            Canvas.text(Canvas.BODY, action, absX + width - 20 - aw, ty, ACTION);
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
        if (!tapped) return;
        boolean onActionArea = action != null && px > absX + width / 2;
        visible = false;
        if (onActionArea && onAction != null) onAction.run();
    }
}
