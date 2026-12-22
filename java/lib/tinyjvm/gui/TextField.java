// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// From TinyJVM (lib/java/tinyjvm/gui).
package tinyjvm.gui;

// A single-line text input with a placeholder. Password mode shows '*' for each character.
public class TextField extends TextInput {
    private boolean password;

    public TextField(int x, int y, int width, int height, String placeholder) {
        super(x, y, width, height, false);
        this.placeholder = placeholder;
    }

    public void setPassword(boolean password) {
        this.password = password;
    }

    @Override
    protected void paint(int ox, int oy) {
        if (!password) {
            paintBox(ox, oy, 6);
            return;
        }
        String real = text;
        StringBuilder stars = new StringBuilder();
        for (int i = 0; i < real.length(); i++) stars.append('*');
        text = stars.toString();
        try {
            paintBox(ox, oy, 6);
        } finally {
            text = real;
        }
    }
}
