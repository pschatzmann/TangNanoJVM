// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// From TinyJVM (lib/java/tinyjvm/gui).
package tinyjvm.gui;

// A multi-line text input: enter starts a new line. The lines are not wrapped; each line is drawn as typed.
public class TextArea extends TextInput {
    public TextArea(int x, int y, int width, int height, String placeholder) {
        super(x, y, width, height, true);
        this.placeholder = placeholder;
    }

    @Override
    protected void paint(int ox, int oy) {
        paintBox(ox, oy, 8);
    }
}
