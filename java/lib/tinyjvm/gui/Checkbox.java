// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// From TinyJVM (lib/java/tinyjvm/gui).
package tinyjvm.gui;

// A checkbox. A tap (touch ended on it) toggles it.
public class Checkbox extends Widget {
    public interface Listener {
        void changed(boolean checked);
    }

    private static final int BORDER = 0x79747E;
    private static final int FILLED = 0x6750A4;
    private static final int ON_PRIMARY = 0xFFFFFF;

    private boolean checked;
    private Listener listener;
    private boolean down;

    public Checkbox(int x, int y, int size, boolean checked) {
        super(x, y, size, size);
        this.checked = checked;
    }

    public boolean isChecked() {
        return checked;
    }

    public void setChecked(boolean checked) {
        this.checked = checked;
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    @Override
    protected void paint(int ox, int oy) {
        absX = ox + x;
        absY = oy + y;
        if (checked) {
            Canvas.fillRoundRect(absX, absY, width, height, 3, FILLED);
            // A tick: two short bars.
            Canvas.fillRect(absX + width / 5, absY + height / 2, width / 3, 2, ON_PRIMARY);
            Canvas.fillRect(absX + width / 2, absY + height / 3, width / 3, 2, ON_PRIMARY);
        } else {
            Canvas.fillRoundRect(absX, absY, width, height, 3, BORDER);
            Canvas.fillRoundRect(absX + 2, absY + 2, width - 4, height - 4, 2, 0xFEF7FF);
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
        if (tapped) {
            checked = !checked;
            if (listener != null) listener.changed(checked);
        }
    }
}
