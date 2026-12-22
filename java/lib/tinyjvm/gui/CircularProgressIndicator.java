// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// From TinyJVM (lib/java/tinyjvm/gui).
package tinyjvm.gui;

// A circular progress indicator for a fraction in [0, 1]: a ring drawn as dots around the circle.
public class CircularProgressIndicator extends Widget {
    private static final int ACTIVE = 0x6750A4;
    private static final int TRACK = 0xE7E0EC;
    private static final int STEPS = 48;

    private float value;

    public CircularProgressIndicator(int x, int y, int size, float value) {
        super(x, y, size, size);
        setValue(value);
    }

    public void setValue(float value) {
        this.value = Math.max(0f, Math.min(1f, value));
    }

    @Override
    protected void paint(int ox, int oy) {
        absX = ox + x;
        absY = oy + y;
        int r = width / 2 - 2;
        int dot = Math.max(3, width / 10);
        int cx = absX + width / 2;
        int cy = absY + height / 2;
        int lit = (int) (STEPS * value);
        for (int i = 0; i < STEPS; i++) {
            double a = 2 * Math.PI * i / STEPS - Math.PI / 2;
            int px = cx + (int) (r * Math.cos(a)) - dot / 2;
            int py = cy + (int) (r * Math.sin(a)) - dot / 2;
            Canvas.fillRoundRect(px, py, dot, dot, dot / 2, i < lit ? ACTIVE : TRACK);
        }
    }
}
