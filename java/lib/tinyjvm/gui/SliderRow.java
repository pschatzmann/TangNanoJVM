// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// From TinyJVM (lib/java/tinyjvm/gui).
package tinyjvm.gui;

// A setting row: a caption above a slider. The change handler gets the new value.
public class SliderRow extends Container {
    private final Slider slider;

    public SliderRow(int x, int y, int width, String caption, float min, float max, float value) {
        super(x, y, width, 48);
        add(new Label(caption, Canvas.BODY, 0, 0, width, 20));
        slider = new Slider(0, 22, width, min, max, value);
        add(slider);
    }

    public float getValue() {
        return slider.getValue();
    }

    public void setListener(Slider.Listener listener) {
        slider.setListener(listener);
    }
}
