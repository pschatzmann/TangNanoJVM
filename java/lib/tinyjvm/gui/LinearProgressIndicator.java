// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// From TinyJVM (lib/java/tinyjvm/gui).
package tinyjvm.gui;

// A horizontal progress bar for a fraction in [0, 1].
public class LinearProgressIndicator extends Widget {
    private static final int ACTIVE = 0x6750A4;
    private static final int TRACK = 0xE7E0EC;

    private float value;

    public LinearProgressIndicator(int x, int y, int width, float value) {
        super(x, y, width, 6);
        setValue(value);
    }

    public void setValue(float value) {
        this.value = Math.max(0f, Math.min(1f, value));
    }

    @Override
    protected void paint(int ox, int oy) {
        absX = ox + x;
        absY = oy + y;
        Canvas.fillRoundRect(absX, absY, width, height, 3, TRACK);
        int w = (int) (width * value);
        if (w > 0) Canvas.fillRoundRect(absX, absY, w, height, 3, ACTIVE);
    }
}
