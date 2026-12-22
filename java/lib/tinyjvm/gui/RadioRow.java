// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// From TinyJVM (lib/java/tinyjvm/gui).
package tinyjvm.gui;

// A setting row: a caption on the left and a radio button on the right.
public class RadioRow extends Container {
    private final RadioButton radio;

    public RadioRow(int x, int y, int width, String caption, boolean selected) {
        super(x, y, width, 40);
        add(new Label(caption, Canvas.BODY, 8, 10, width - 48, 20));
        radio = new RadioButton(width - 32, 8, 24, selected);
        add(radio);
    }

    public boolean isSelected() {
        return radio.isSelected();
    }

    public void setOnSelected(Runnable handler) {
        radio.setOnSelected(handler);
    }
}
