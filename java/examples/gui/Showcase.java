// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// From TinyJVM examples/UiDemo (runs unchanged in the 240 x 320 viewport).
import tinyjvm.gui.AppBar;
import tinyjvm.gui.Badge;
import tinyjvm.gui.Canvas;
import tinyjvm.gui.Card;
import tinyjvm.gui.Checkbox;
import tinyjvm.gui.Chip;
import tinyjvm.gui.Container;
import tinyjvm.gui.Divider;
import tinyjvm.gui.FloatingActionButton;
import tinyjvm.gui.Gui;
import tinyjvm.gui.LinearProgressIndicator;
import tinyjvm.gui.Label;
import tinyjvm.gui.RadioButton;
import tinyjvm.gui.RadioGroup;
import tinyjvm.gui.Slider;

// The widgets ported so far, on one screen: the value of the slider is shown by the progress bar.
public class Showcase {
    public static void main(String[] args) throws InterruptedException {
        Container root = new Container(0, 0, 240, 320);
        root.add(new AppBar(0, 0, 240, 36, "Showcase"));

        root.add(new Card(8, 44, 224, 56, "Card", "A card with a title and a text"));

        final Label status = new Label("Nothing changed", Canvas.BODY, 8, 110, 224, 20);
        root.add(status);

        Checkbox box = new Checkbox(16, 136, 20, false);
        box.setListener(new Checkbox.Listener() {
            public void changed(boolean checked) {
                status.setText(checked ? "Checked" : "Unchecked");
            }
        });
        root.add(box);

        RadioButton small = new RadioButton(56, 136, 20, true);
        RadioButton large = new RadioButton(88, 136, 20, false);
        root.add(small);
        root.add(large);
        RadioGroup size = new RadioGroup();
        size.add(small);
        size.add(large);
        size.setListener(new RadioGroup.Listener() {
            public void changed(int index) {
                status.setText(index == 0 ? "Small" : "Large");
            }
        });

        Chip chip = new Chip(122, 134, "Chip", true, false);
        root.add(chip);

        final Slider slider = new Slider(8, 170, 224, 0f, 1f, 0.3f);
        root.add(slider);

        final LinearProgressIndicator progress = new LinearProgressIndicator(8, 200, 224, 0.3f);
        root.add(progress);
        slider.setListener(new Slider.Listener() {
            public void changed(float value) {
                progress.setValue(value);
            }
        });

        root.add(new Badge(190, 226, "9"));
        root.add(new Divider(8, 246, 224));
        root.add(new FloatingActionButton(170, 262, 56, 40, "FAB"));

        Gui.run(root);
    }
}
