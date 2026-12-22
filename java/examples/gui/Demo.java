// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// From TinyJVM examples/UiDemo (runs unchanged in the 240 x 320 viewport).
import tinyjvm.gui.Button;
import tinyjvm.gui.Canvas;
import tinyjvm.gui.Container;
import tinyjvm.gui.Gui;
import tinyjvm.gui.Label;
import tinyjvm.gui.Switch;

// A label, a button that counts its taps, and a switch.
public class Demo {
    public static void main(String[] args) throws InterruptedException {
        Container root = new Container(0, 0, 240, 320);
        final Label title = new Label("Hello from Java", Canvas.TITLE, 16, 24, 208, 28);
        root.add(title);

        final int[] taps = {0};
        Button tap = new Button("Tap me", 60, 90, 120, 40);
        tap.setOnClick(new Runnable() {
            public void run() {
                taps[0]++;
                title.setText("Tapped " + taps[0] + " times");
            }
        });
        root.add(tap);

        Switch sw = new Switch(60, 160, 56, 28, false);
        sw.setListener(new Switch.Listener() {
            public void changed(boolean on) {
                title.setText(on ? "Switch on" : "Switch off");
            }
        });
        root.add(sw);

        System.out.println("demo: starting the frame loop");
        Gui.run(root);
    }
}
