// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// From TinyJVM (lib/java/tinyjvm/gui).
package tinyjvm.gui;

// WiFi selection and login: the state of the connection, the SSID with a button that opens the list of the
// scanned networks, the password (masked, with "Show password"), Connect (Disconnect while connected) and
// Cancel (leaves the page without connecting). Once the connection works, the page shows "Connected" for a
// moment and then calls onDone.
//
// The page polls the WiFi while it is painted (every 250 ms), so it needs no thread of its own; the networks
// arrive through the WifiControl.Listener. While the list is open the WiFi scans continuously, so the list grows
// as networks are discovered; its first row shows the scan and clears the list and scans again when tapped.
public class WifiLoginPage extends Container {
    private static final long POLL_MILLIS = 250;
    private static final long DONE_MILLIS = 1500;
    private static final int MAX_LISTED = 6;   // the rows that fit below the scan row on a 320 pixel screen

    private final WifiControl wifi;
    private final Runnable onDone;
    private final Label status;
    private final TextField ssid;
    private final TextField password;
    private final Button connect;
    private final Button cancel;
    private final Menu popup;

    private boolean popupOpen;
    private boolean listChanged;
    private int lastState = WifiControl.DISCONNECTED;
    private long lastPoll;
    private long doneAt;

    public WifiLoginPage(int x, int y, int width, int height, WifiControl wifi, Runnable onDone) {
        super(x, y, width, height);
        this.wifi = wifi;
        this.onDone = onDone;

        final int m = 8;
        final int w = width - 2 * m;
        final int half = (w - 8) / 2;
        add(new Label("WiFi", Canvas.TITLE, m, 6, w, 18));
        status = new Label("", Canvas.BODY, m, 28, w, 16);
        add(status);

        ssid = new TextField(m, 50, w - 44, 44, "Network (SSID)");
        add(ssid);
        IconButton list = new IconButton(m + w - 40, 54, 36, "menu", IconButton.STANDARD);
        list.setOnClick(new Runnable() {
            public void run() {
                showNetworks();
            }
        });
        add(list);

        password = new TextField(m, 100, w, 44, "Password");
        password.setPassword(true);
        password.setOnSubmit(new Runnable() {
            public void run() {
                connectFromFields();  // Enter on the keyboard connects
            }
        });
        add(password);
        SwitchRow showPassword = new SwitchRow(m, 150, w, "Show password", false);
        showPassword.setListener(new Switch.Listener() {
            public void changed(boolean on) {
                password.setPassword(!on);
            }
        });
        add(showPassword);

        connect = new Button("Connect", m, 196, half, 32);
        connect.setOnClick(new Runnable() {
            public void run() {
                if (wifi.state() == WifiControl.CONNECTED) {
                    disconnect();
                } else {
                    connectFromFields();
                }
            }
        });
        add(connect);
        cancel = new Button("Cancel", m + half + 8, 196, half, 32);
        cancel.setOnClick(new Runnable() {
            public void run() {
                TextInput.unfocus();
                if (WifiLoginPage.this.onDone != null) WifiLoginPage.this.onDone.run();
            }
        });
        add(cancel);

        // the pop-up list of the networks: added last, so that it is on top
        popup = new Menu(12, 20, width - 24);
        popup.setOnScrim(new Runnable() {
            public void run() {
                closeList();
            }
        });
        add(popup);

        wifi.setListener(new WifiControl.Listener() {
            public void networkFound(WifiNetwork network) {
                listChanged = true;
            }

            public void networkChanged(WifiNetwork network) {
                listChanged = true;
            }

            public void scanFinished(int count) {
                listChanged = true;
            }
        });
    }

    // The page is shown: take the SSID of the connection and scan once if there are no networks yet.
    public void onShow() {
        if (ssid.getText().isEmpty()) ssid.setText(wifi.ssid());
        lastState = wifi.state();
        doneAt = 0;
        if (wifi.networks().length == 0) wifi.scan();
        refresh();
    }

    // The page is hidden: hide the keyboard and the list.
    public void onHide() {
        TextInput.unfocus();
        popup.setVisible(false);
        closeList();
        doneAt = 0;
    }

    @Override
    protected void paint(int ox, int oy) {
        poll();
        super.paint(ox, oy);
    }

    private void poll() {
        long now = System.currentTimeMillis();
        if (now - lastPoll < POLL_MILLIS) return;
        lastPoll = now;
        boolean changed = false;
        boolean wasScanning = wifi.isScanning();
        wifi.poll();  // delivers the events of a finished scan to the listener above
        if (listChanged || wasScanning != wifi.isScanning()) {
            listChanged = false;
            if (popupOpen) fillPopup();
            changed = true;
        }
        int state = wifi.state();
        if (state != lastState) {
            // a new connection: show "Connected" briefly, then leave the page
            if (state == WifiControl.CONNECTED) doneAt = now + DONE_MILLIS;
            lastState = state;
            changed = true;
        }
        if (doneAt != 0 && now >= doneAt) {
            doneAt = 0;
            if (onDone != null) onDone.run();
        }
        if (changed) refresh();
    }

    private void showNetworks() {
        TextInput.unfocus();
        wifi.setContinuousScan(true);
        wifi.scan();
        fillPopup();
        popup.show();
        popupOpen = true;
        refresh();
    }

    // The list is closed: the continuous scan ends.
    private void closeList() {
        popupOpen = false;
        wifi.setContinuousScan(false);
    }

    // Fills the list: the row of the scan, then the strongest networks found so far.
    private void fillPopup() {
        popup.clear();
        WifiNetwork[] networks = wifi.networks();
        String scan = wifi.isScanning() ? "Scanning ... " + networks.length + " found"
                                        : networks.length == 0 ? "No networks found" : networks.length + " networks";
        popup.addAction(scan, new RefreshIcon(), new Menu.Item() {
            public void run() {
                wifi.clearNetworks();  // start over: the networks that are gone disappear
                wifi.scan();
                fillPopup();
            }
        });
        final String current = wifi.state() == WifiControl.CONNECTED ? wifi.ssid() : "";
        for (int i = 0; i < networks.length && i < MAX_LISTED; i++) {
            final WifiNetwork n = networks[i];
            String label = (n.ssid.equals(current) ? "* " : "") + n.ssid;
            popup.addItem(label, new WifiSignalIcon(n), new Menu.Item() {
                public void run() {
                    select(n);
                }
            });
        }
    }

    private void select(WifiNetwork n) {
        closeList();
        ssid.setText(n.ssid);
        password.setText("");
        if (n.secure) {
            password.focus();  // the keyboard is for the password
        } else {
            connectFromFields();
        }
    }

    private void connectFromFields() {
        if (ssid.getText().isEmpty()) return;
        TextInput.unfocus();
        wifi.connect(ssid.getText(), password.getText());
        lastState = WifiControl.CONNECTING;
        refresh();
    }

    private void disconnect() {
        TextInput.unfocus();
        wifi.disconnect();
        lastState = wifi.state();  // not a new connection: the page stays
        doneAt = 0;
        refresh();
    }

    private void refresh() {
        String name = wifi.ssid();
        switch (wifi.state()) {
            case WifiControl.CONNECTED:
                status.setText("Connected to " + name + " (" + wifi.ip() + ")");
                break;
            case WifiControl.CONNECTING:
                status.setText("Connecting to " + name + " ...");
                break;
            case WifiControl.FAILED:
                status.setText("Could not connect to " + name + ": check the password");
                break;
            default:
                status.setText(wifi.isScanning() ? "Not connected - scanning for networks ..."
                                        : "Not connected: select a network");
                break;
        }
        connect.setLabel(wifi.state() == WifiControl.CONNECTED ? "Disconnect" : "Connect");
    }
}
