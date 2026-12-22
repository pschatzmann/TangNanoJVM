// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// From TinyJVM (lib/java/tinyjvm/gui).
package tinyjvm.gui;

import java.util.ArrayList;

// The WiFi of a device as WifiLoginPage uses it. The calls return at once: the scan and the connection run
// in the background. Implementations: SimulatedWifi (desktop, tests), DeviceWifi (the board's WiFi).
//
// The networks of the scans are delivered to a Listener: networkFound() for a network that no scan has
// reported before, networkChanged() when the signal of a known network changes (by at least one bar), and
// scanFinished() at the end of each scan. The events are delivered by poll(), which the program calls
// regularly on its own thread (WifiLoginPage does it in every frame): the WiFi of a board runs on a task of
// its own, which must not call into the VM. With setContinuousScan(true) a new scan starts as soon as one
// has finished, so that the list grows as networks are discovered.
public abstract class WifiControl {
    public static final int DISCONNECTED = 0;
    public static final int CONNECTING = 1;
    public static final int CONNECTED = 2;
    public static final int FAILED = 3;

    // Receives the networks of the scans (see the class comment).
    public interface Listener {
        void networkFound(WifiNetwork network);

        void networkChanged(WifiNetwork network);

        // A scan has ended; `count` is the number of networks known so far.
        void scanFinished(int count);
    }

    private final ArrayList<WifiNetwork> known = new ArrayList<WifiNetwork>();
    private Listener listener;
    private boolean scanning;
    private boolean continuous;

    // ---- for the implementations ----

    // Starts a scan of the networks in the background.
    protected abstract void startScan();

    // The networks of a finished scan, once: returns them when the scan has finished, and null while it runs
    // or when the result was already taken.
    protected abstract WifiNetwork[] scanResult();

    // ---- for the program ----

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    // Starts a scan, unless one is running.
    public void scan() {
        if (scanning) return;
        startScan();
        scanning = true;
    }

    public boolean isScanning() {
        return scanning;
    }

    // Scan again and again while on (the first scan starts with the next poll()).
    public void setContinuousScan(boolean on) {
        continuous = on;
    }

    // The networks found so far, the strongest first.
    public WifiNetwork[] networks() {
        WifiNetwork[] out = known.toArray(new WifiNetwork[known.size()]);
        // insertion sort by signal: the lists are short
        for (int i = 1; i < out.length; i++) {
            WifiNetwork n = out[i];
            int j = i - 1;
            while (j >= 0 && out[j].rssi < n.rssi) {
                out[j + 1] = out[j];
                j--;
            }
            out[j + 1] = n;
        }
        return out;
    }

    // Forgets the networks found so far (the next scan reports them as found again).
    public void clearNetworks() {
        known.clear();
    }

    // Takes the result of a finished scan and delivers the events; starts the next scan when scanning
    // continuously. Call it regularly from the program's thread.
    public void poll() {
        if (!scanning) {
            if (continuous) scan();
            return;
        }
        WifiNetwork[] found = scanResult();
        if (found == null) return;
        scanning = false;
        for (WifiNetwork n : found) merge(n);
        if (listener != null) listener.scanFinished(known.size());
        if (continuous) scan();
    }

    private void merge(WifiNetwork n) {
        if (n.ssid == null || n.ssid.isEmpty()) return;  // a hidden network: it cannot be chosen by name
        for (int i = 0; i < known.size(); i++) {
            WifiNetwork old = known.get(i);
            if (old.ssid.equals(n.ssid)) {
                known.set(i, n);
                if (old.bars() != n.bars() && listener != null) listener.networkChanged(n);
                return;
            }
        }
        known.add(n);
        if (listener != null) listener.networkFound(n);
    }

    // Connects in the background. The state becomes CONNECTED or FAILED when it is done.
    public abstract void connect(String ssid, String password);

    public abstract void disconnect();

    public abstract int state();

    // The network that is connected or being connected to.
    public abstract String ssid();

    // The IP address while connected.
    public abstract String ip();
}
