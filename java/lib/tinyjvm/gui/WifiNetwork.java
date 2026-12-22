// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// From TinyJVM (lib/java/tinyjvm/gui).
package tinyjvm.gui;

// A network found by a scan: its name, its signal strength in dBm and whether it needs a password.
public final class WifiNetwork {
    public final String ssid;
    public final int rssi;
    public final boolean secure;

    public WifiNetwork(String ssid, int rssi, boolean secure) {
        this.ssid = ssid;
        this.rssi = rssi;
        this.secure = secure;
    }

    // The signal strength as 0 to 4 bars.
    public int bars() {
        return rssi >= -55 ? 4 : rssi >= -65 ? 3 : rssi >= -75 ? 2 : rssi >= -85 ? 1 : 0;
    }
}
