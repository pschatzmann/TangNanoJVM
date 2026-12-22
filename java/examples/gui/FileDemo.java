// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// From TinyJVM examples/UiDemo (runs unchanged in the 240 x 320 viewport).
import java.io.File;

import tinyjvm.gui.AppBar;
import tinyjvm.gui.Button;
import tinyjvm.gui.Canvas;
import tinyjvm.gui.Container;
import tinyjvm.gui.FileDialog;
import tinyjvm.gui.Gui;
import tinyjvm.gui.Label;

// The file dialog: a button opens it, and the chosen file is shown. It starts on the microSD card (/sd) when the
// device has mounted one, else in the working directory (the desktop).
public class FileDemo {
    public static void main(String[] args) throws InterruptedException {
        Container root = new Container(0, 0, 240, 320);
        root.add(new AppBar(0, 0, 240, 36, "Files"));
        final Label path = new Label("No file chosen", Canvas.BODY, 16, 56, 208, 20);
        root.add(path);
        final Label size = new Label("", Canvas.BODY, 16, 80, 208, 20);
        root.add(size);

        String start = new File("/sd").isDirectory() ? "/sd" : System.getProperty("user.dir");
        if (start == null) start = "/";
        final String home = start;

        final FileDialog dialog = new FileDialog(0, 0, 240, 320, "Choose a file");
        dialog.setRoot(home);
        dialog.setListener(new FileDialog.Listener() {
            public void selected(String file) {
                path.setText(new File(file).getName());
                size.setText(new File(file).length() + " bytes");
            }

            public void cancelled() {
                path.setText("Cancelled");
                size.setText("");
            }
        });

        Button choose = new Button("Choose a file", 40, 130, 160, 40);
        choose.setOnClick(new Runnable() {
            public void run() {
                dialog.open(dialog.isVisible() ? dialog.directory() : home);
            }
        });
        root.add(choose);
        root.add(dialog);   // the last child: drawn over the screen

        Gui.run(root);
    }
}
