// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// From TinyJVM examples/UiDemo (runs unchanged in the 240 x 320 viewport).
import tinyjvm.gui.AppBar;
import tinyjvm.gui.Button;
import tinyjvm.gui.Canvas;
import tinyjvm.gui.Container;
import tinyjvm.gui.DeviceWifi;
import tinyjvm.gui.Gui;
import tinyjvm.gui.Keyboard;
import tinyjvm.gui.Label;
import tinyjvm.gui.TextInput;
import tinyjvm.gui.WifiControl;
import tinyjvm.gui.WifiLoginPage;

// The WiFi login as in the wifi-login example: the login page is shown at startup unless the device is
// connected. After the login (or Cancel) the home page shows the state of the connection, with a button
// that comes back to the login page. The board scans and connects with its WiFi (DeviceWifi); the desktop has
// none and uses SimulatedWifi, where the password of a secured network is "demo".
public class WifiDemo {
    private static final WifiControl wifi = DeviceWifi.create();
    private static Container home;
    private static WifiLoginPage login;
    private static Label state;

    static void showLogin() {
        home.setVisible(false);
        login.setVisible(true);
        login.onShow();
    }

    static void showHome() {
        login.onHide();
        login.setVisible(false);
        state.setText(wifi.state() == WifiControl.CONNECTED ? "Connected to " + wifi.ssid() : "Not connected");
        home.setVisible(true);
    }

    public static void main(String[] args) throws InterruptedException {
        Container root = new Container(0, 0, 240, 320);

        home = new Container(0, 0, 240, 320);
        home.add(new AppBar(0, 0, 240, 36, "WiFi"));
        state = new Label("", Canvas.BODY, 16, 56, 208, 20);
        home.add(state);
        Button settings = new Button("WiFi settings", 16, 92, 208, 36);
        settings.setOnClick(new Runnable() {
            public void run() {
                showLogin();
            }
        });
        home.add(settings);

        login = new WifiLoginPage(0, 0, 240, 320, wifi, new Runnable() {
            public void run() {
                showHome();
            }
        });

        Keyboard keyboard = new Keyboard(0, 200, 240, 120);
        TextInput.useKeyboard(keyboard);

        root.add(home);
        root.add(login);
        root.add(keyboard);  // last: on top of the pages

        if (wifi.state() == WifiControl.CONNECTED) {
            showHome();
        } else {
            home.setVisible(false);
            login.setVisible(true);
            login.onShow();
        }
        Gui.run(root);
    }
}
