// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// From TinyJVM (lib/java/tinyjvm/gui).
package tinyjvm.gui;

// A setting row: a caption on the left and a switch on the right.
public class SwitchRow extends Container {
    private final Switch sw;

    public SwitchRow(int x, int y, int width, String caption, boolean on) {
        super(x, y, width, 40);
        add(new Label(caption, Canvas.BODY, 8, 10, width - 80, 20));
        sw = new Switch(width - 64, 6, 56, 28, on);
        add(sw);
    }

    public boolean isOn() {
        return sw.isOn();
    }

    public void setListener(Switch.Listener listener) {
        sw.setListener(listener);
    }
}
