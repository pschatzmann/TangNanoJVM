// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// From TinyJVM examples/UiDemo (runs unchanged in the 240 x 320 viewport).
import tinyjvm.gui.AppBar;
import tinyjvm.gui.Button;
import tinyjvm.gui.CircularProgressIndicator;
import tinyjvm.gui.Container;
import tinyjvm.gui.Dialog;
import tinyjvm.gui.Gui;
import tinyjvm.gui.Label;
import tinyjvm.gui.ListItem;
import tinyjvm.gui.SegmentedButton;
import tinyjvm.gui.Snackbar;
import tinyjvm.gui.TabBar;

// Tabs switch between two pages; a dialog opens from a button and closes with its own OK button.
public class Showcase2 {
    public static void main(String[] args) throws InterruptedException {
        Container root = new Container(0, 0, 240, 320);
        root.add(new AppBar(0, 0, 240, 36, "Showcase 2"));

        final TabBar tabs = new TabBar(0, 36, 240, 36);
        tabs.addTab("Lists");
        tabs.addTab("Controls");
        root.add(tabs);

        final Container listPage = new Container(0, 80, 240, 240);
        final Container controlPage = new Container(0, 80, 240, 240);
        root.add(listPage);
        root.add(controlPage);

        final Label status = new Label("Tab: Lists", 1, 8, 296, 224, 20);
        root.add(status);

        ListItem item = new ListItem(0, 0, 240, 52, "Wi-Fi");
        item.setSupportingText("Connected to Home");
        item.setOnClick(new Runnable() {
            public void run() {
                status.setText("Wi-Fi tapped");
            }
        });
        listPage.add(item);
        ListItem item2 = new ListItem(0, 56, 240, 52, "Bluetooth");
        item2.setSupportingText("Off");
        listPage.add(item2);
        listPage.add(new CircularProgressIndicator(96, 130, 48, 0.65f));

        final SegmentedButton segments = new SegmentedButton(8, 0, 224, 32);
        segments.addSegment("Day");
        segments.addSegment("Week");
        segments.addSegment("Month");
        segments.setListener(new SegmentedButton.Listener() {
            public void changed(int index) {
                status.setText("Period " + index);
            }
        });
        controlPage.add(segments);

        final Snackbar snack = new Snackbar(0, 150, 240, 40);
        root.add(snack);
        Button saveButton = new Button("Save", 8, 60, 100, 36);
        saveButton.setOnClick(new Runnable() {
            public void run() {
                snack.show("Saved", "Undo");
            }
        });
        controlPage.add(saveButton);

        final Dialog dialog = new Dialog(16, 40, 208, 180, "Dialog", "Are you sure?");
        Button ok = new Button("OK", 120, 120, 72, 32);
        ok.setOnClick(new Runnable() {
            public void run() {
                dialog.hide();
                status.setText("Dialog OK");
            }
        });
        dialog.add(ok);
        root.add(dialog);
        Button openDialog = new Button("Open dialog", 118, 60, 110, 36);
        openDialog.setOnClick(new Runnable() {
            public void run() {
                dialog.show();
            }
        });
        controlPage.add(openDialog);

        listPage.setVisible(true);
        controlPage.setVisible(false);
        tabs.setListener(new TabBar.Listener() {
            public void changed(int index) {
                listPage.setVisible(index == 0);
                controlPage.setVisible(index == 1);
                status.setText(index == 0 ? "Tab: Lists" : "Tab: Controls");
            }
        });

        Gui.run(root);
    }
}
