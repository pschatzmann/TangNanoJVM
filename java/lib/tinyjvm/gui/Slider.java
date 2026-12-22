// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// From TinyJVM (lib/java/tinyjvm/gui).
package tinyjvm.gui;

// A horizontal slider for a value in [min, max]. Touch and drag set the value.
public class Slider extends Widget {
    public interface Listener {
        void changed(float value);
    }

    private static final int ACTIVE = 0x6750A4;
    private static final int INACTIVE = 0xE7E0EC;
    private static final int THUMB = 0x6750A4;

    private final float min;
    private final float max;
    private float value;
    private Listener listener;

    public Slider(int x, int y, int width, float min, float max, float value) {
        super(x, y, width, 24);
        this.min = min;
        this.max = max;
        this.value = value;
    }

    public float getValue() {
        return value;
    }

    public void setValue(float value) {
        this.value = Math.max(min, Math.min(max, value));
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    @Override
    protected void paint(int ox, int oy) {
        absX = ox + x;
        absY = oy + y;
        int track = height - 8;
        int ty = absY + (height - track) / 2;
        int thumbX = absX + (int) ((width - 12) * fraction());
        Canvas.fillRoundRect(absX, ty, width, track, track / 2, INACTIVE);
        Canvas.fillRoundRect(absX, ty, thumbX - absX + 6, track, track / 2, ACTIVE);
        Canvas.fillRoundRect(thumbX, absY, 12, height, 6, THUMB);
    }

    private float fraction() {
        return max > min ? (value - min) / (max - min) : 0f;
    }

    @Override
    protected void press(int px, int py) {
        setFromX(px);
    }

    @Override
    protected void drag(int px, int py) {
        setFromX(px);
    }

    private void setFromX(int px) {
        float f = (px - absX - 6) / (float) (width - 12);
        f = Math.max(0f, Math.min(1f, f));
        setValue(min + f * (max - min));
        if (listener != null) listener.changed(value);
    }
}
