// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// From TinyJVM examples/UiDemo (runs unchanged in the 240 x 320 viewport).
import tinyjvm.gui.AppBar;
import tinyjvm.gui.Container;
import tinyjvm.gui.Gui;
import tinyjvm.gui.IconButton;
import tinyjvm.gui.LineChart;
import tinyjvm.gui.Menu;
import tinyjvm.gui.NavigationBar;
import tinyjvm.gui.RadioRow;
import tinyjvm.gui.SliderRow;
import tinyjvm.gui.SwitchRow;
import tinyjvm.gui.Tooltip;

// Icons, a menu, a tooltip, a line chart fed by a slider, the setting rows and a navigation bar.
public class Showcase3 {
    public static void main(String[] args) throws InterruptedException {
        Container root = new Container(0, 0, 240, 320);
        final AppBar bar = new AppBar(0, 0, 240, 36, "Showcase 3");
        root.add(bar);

        final Tooltip tooltip = new Tooltip();

        final Menu menu = new Menu(104, 84, 140);
        menu.addItem("Copy", new Menu.Item() {
            public void run() {
                bar.setTitle("Copy");
            }
        });
        menu.addItem("Paste", new Menu.Item() {
            public void run() {
                bar.setTitle("Paste");
            }
        });

        IconButton plus = new IconButton(8, 44, 36, "plus", IconButton.FILLED);
        plus.setOnClick(new Runnable() {
            public void run() {
                bar.setTitle("Plus");
            }
        });
        root.add(plus);
        IconButton minus = new IconButton(52, 44, 36, "minus", IconButton.TONAL);
        root.add(minus);
        IconButton menuIcon = new IconButton(96, 44, 36, "menu", IconButton.STANDARD);
        menuIcon.setOnClick(new Runnable() {
            public void run() {
                menu.show();
            }
        });
        root.add(menuIcon);
        final IconButton close = new IconButton(140, 44, 36, "close", IconButton.STANDARD);
        close.setOnClick(new Runnable() {
            public void run() {
                tooltip.showFor(close.getX(), close.getY(), 36, 36, "Close", 1500);
            }
        });
        root.add(close);
        root.add(new IconButton(184, 44, 36, "check", IconButton.FILLED));

        final LineChart chart = new LineChart(8, 88, 224, 66, "Values");
        final int series = chart.addSeries(0x6750A4);
        for (int i = 0; i < 8; i++) chart.addValue(series, 0.3f + 0.05f * i);
        root.add(chart);

        SliderRow volume = new SliderRow(8, 156, 224, "Volume", 0f, 1f, 0.4f);
        volume.setListener(new tinyjvm.gui.Slider.Listener() {
            public void changed(float value) {
                chart.addValue(series, value);
            }
        });
        root.add(volume);

        root.add(new SwitchRow(8, 206, 224, "Wi-Fi", true));
        root.add(new RadioRow(8, 244, 224, "Option", false));

        NavigationBar nav = new NavigationBar(0, 284, 240, 36);
        nav.addDestination("Home");
        nav.addDestination("Search");
        nav.addDestination("Menu");
        nav.setSelected(0);
        root.add(nav);

        // Added last: a child is painted over the ones added before it.
        root.add(tooltip);
        root.add(menu);

        Gui.run(root);
    }
}
