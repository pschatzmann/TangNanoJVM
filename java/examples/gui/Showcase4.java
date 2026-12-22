// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// From TinyJVM examples/UiDemo (runs unchanged in the 240 x 320 viewport).
import tinyjvm.gui.AppBar;
import tinyjvm.gui.Container;
import tinyjvm.gui.Gui;
import tinyjvm.gui.Keyboard;
import tinyjvm.gui.Label;
import tinyjvm.gui.SearchBar;
import tinyjvm.gui.TextArea;
import tinyjvm.gui.TextField;
import tinyjvm.gui.TextInput;

// Text inputs with the on-screen keyboard. A tap on an input shows the keyboard; the keys go to the focused input
// (also the keys of the desktop keyboard).
public class Showcase4 {
    public static void main(String[] args) throws InterruptedException {
        Container root = new Container(0, 0, 240, 320);
        root.add(new AppBar(0, 0, 240, 36, "Text input"));

        final Label echo = new Label("", 0, 8, 172, 224, 20);
        root.add(new TextField(8, 44, 224, 36, "Name"));
        root.add(new SearchBar(8, 88, 224, 36, "Search"));
        root.add(new TextArea(8, 132, 224, 56, "Notes"));
        root.add(echo);

        Keyboard keyboard = new Keyboard(0, 200, 240, 120);
        TextInput.useKeyboard(keyboard);
        root.add(keyboard);

        Gui.run(root);
    }
}
