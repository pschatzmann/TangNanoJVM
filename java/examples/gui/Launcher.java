// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// From TinyJVM examples/UiDemo (runs unchanged in the 240 x 320 viewport).
import tinyjvm.gui.AppBar;
import tinyjvm.gui.Button;
import tinyjvm.gui.Container;
import tinyjvm.gui.Gui;
import tinyjvm.gui.IconButton;

// The menu of the demos of this folder. A button starts the main() of a demo: while the frame loop runs,
// the demo's Gui.run() only replaces the screen and returns (see Gui), so the launcher then adds a
// home button to the demo's screen, in the top right corner of its app bar, which comes back here.
public class Launcher {
    private static final String[] TITLES = {"Demo", "Showcase", "Showcase 2", "Showcase 3", "Text input", "WiFi", "Files"};
    private static Container menu;

    // Starts demo `index` (an entry of TITLES).
    static void start(int index) throws InterruptedException {
        switch (index) {
            case 0: Demo.main(null); break;
            case 1: Showcase.main(null); break;
            case 2: Showcase2.main(null); break;
            case 3: Showcase3.main(null); break;
            case 4: Showcase4.main(null); break;
            case 5: WifiDemo.main(null); break;
            default: FileDemo.main(null); break;
        }
        IconButton home = new IconButton(204, 2, 32, "close", IconButton.STANDARD);
        home.setOnClick(new Runnable() {
            public void run() {
                Gui.show(menu);
            }
        });
        Gui.screen().add(home);
    }

    public static void main(String[] args) throws InterruptedException {
        menu = new Container(0, 0, 240, 320);
        menu.add(new AppBar(0, 0, 240, 36, "TinyJVM demos"));
        for (int i = 0; i < TITLES.length; i++) {
            final int index = i;
            Button b = new Button(TITLES[i], 20, 44 + i * 39, 200, 33);
            b.setOnClick(new Runnable() {
                public void run() {
                    try {
                        start(index);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }
            });
            menu.add(b);
        }
        System.out.println("launcher: starting the frame loop");
        Gui.run(menu);
    }
}
