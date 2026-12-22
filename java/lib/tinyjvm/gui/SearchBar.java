// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// From TinyJVM (lib/java/tinyjvm/gui).
package tinyjvm.gui;

// A search field: a rounded pill with a placeholder.
public class SearchBar extends TextInput {
    public SearchBar(int x, int y, int width, int height, String placeholder) {
        super(x, y, width, height, false);
        this.placeholder = placeholder;
    }

    @Override
    protected void paint(int ox, int oy) {
        paintBox(ox, oy, height / 2);
    }
}
