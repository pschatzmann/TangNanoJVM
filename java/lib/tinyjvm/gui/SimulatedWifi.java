// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// From TinyJVM (lib/java/tinyjvm/gui).
package tinyjvm.gui;

// WiFi without hardware, for the desktop and tests: a fixed list of networks. A scan takes a moment, and so
// does a connection. The networks are discovered one by one: the first scan finds two, each further scan one
// more. An open network connects; a secured one connects only with the password "demo".
public class SimulatedWifi extends WifiControl {
    private static final long SCAN_MILLIS = 1200;
    private static final long CONNECT_MILLIS = 1500;
    private static final String PASSWORD = "demo";

    private final WifiNetwork[] networks = {
        new WifiNetwork("Home", -42, true),
        new WifiNetwork("Cafe", -63, false),
        new WifiNetwork("Office", -78, true),
        new WifiNetwork("Neighbour", -89, true),
    };

    private boolean scanning;
    private long scanEnds;
    private boolean scanReady;
    private int scans;

    private int state = DISCONNECTED;
    private String ssid = "";
    private String pendingSsid = "";
    private String pendingPassword = "";
    private long connectEnds;

    @Override
    protected void startScan() {
        if (!scanning) {
            scanning = true;
            scanReady = false;
            scanEnds = System.currentTimeMillis() + SCAN_MILLIS;
        }
    }

    @Override
    protected WifiNetwork[] scanResult() {
        advance();
        if (!scanReady) return null;
        scanReady = false;
        scans++;
        WifiNetwork[] found = new WifiNetwork[Math.min(networks.length, scans + 1)];
        for (int i = 0; i < found.length; i++) found[i] = networks[i];
        return found;
    }

    @Override
    public void connect(String ssid, String password) {
        pendingSsid = ssid;
        pendingPassword = password;
        this.ssid = ssid;
        state = CONNECTING;
        connectEnds = System.currentTimeMillis() + CONNECT_MILLIS;
    }

    @Override
    public void disconnect() {
        state = DISCONNECTED;
        ssid = "";
    }

    @Override
    public int state() {
        advance();
        return state;
    }

    @Override
    public String ssid() {
        return ssid;
    }

    @Override
    public String ip() {
        return state == CONNECTED ? "192.168.1.42" : "";
    }

    // Moves the scan and the connection on when their time has come.
    private void advance() {
        long now = System.currentTimeMillis();
        if (scanning && now >= scanEnds) {
            scanning = false;
            scanReady = true;
        }
        if (state == CONNECTING && now >= connectEnds) {
            boolean ok = !isSecured(pendingSsid) || PASSWORD.equals(pendingPassword);
            state = ok ? CONNECTED : FAILED;
        }
    }

    private boolean isSecured(String name) {
        for (WifiNetwork n : networks) {
            if (n.ssid.equals(name)) return n.secure;
        }
        return false;
    }
}
