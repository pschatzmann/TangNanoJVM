// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// From TinyJVM (lib/java/tinyjvm/gui).
package tinyjvm.gui;

// An on/off switch. A tap (touch ended on it) toggles it.
public class Switch extends Widget {
    public interface Listener {
        void changed(boolean on);
    }

    private static final int TRACK_ON = 0x6750A4;
    private static final int TRACK_OFF = 0xE7E0EC;
    private static final int THUMB = 0xFFFFFF;
    private static final int THUMB_OFF = 0x79747E;

    private boolean on;
    private Listener listener;
    private boolean down;

    public Switch(int x, int y, int width, int height, boolean on) {
        super(x, y, width, height);
        this.on = on;
    }

    public boolean isOn() {
        return on;
    }

    public void setOn(boolean on) {
        this.on = on;
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    @Override
    protected void paint(int ox, int oy) {
        absX = ox + x;
        absY = oy + y;
        Canvas.fillRoundRect(absX, absY, width, height, height / 2, on ? TRACK_ON : TRACK_OFF);
        int r = height / 2 - 3;
        int cx = on ? absX + width - height / 2 : absX + height / 2;
        Canvas.fillRoundRect(cx - r, absY + 3, 2 * r, 2 * r, r, on ? THUMB : THUMB_OFF);
    }

    @Override
    protected void press(int px, int py) {
        down = true;
    }

    @Override
    protected void release(int px, int py) {
        boolean tapped = down && containsLastPaint(px, py);
        down = false;
        if (tapped) {
            on = !on;
            if (listener != null) listener.changed(on);
        }
    }
}
