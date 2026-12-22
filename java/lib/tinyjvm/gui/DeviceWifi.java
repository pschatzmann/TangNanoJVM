// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// From TinyJVM (lib/java/tinyjvm/gui).
package tinyjvm.gui;

// The WiFi of the board (the natives of src/tinyjvm/gui/WifiNatives.h, over the Arduino WiFi class). The scan
// and the connection run in the background, as WifiControl requires. On a platform without WiFi (the desktop)
// available() is false: create() then returns a SimulatedWifi.
public class DeviceWifi extends WifiControl {
    // The Arduino wl_status_t values that status0() returns.
    private static final int WL_NO_SSID_AVAIL = 1;
    private static final int WL_CONNECTED = 3;
    private static final int WL_CONNECT_FAILED = 4;
    // How long a connection may take before it counts as failed.
    private static final long CONNECT_TIMEOUT_MILLIS = 15000;

    private boolean connecting;
    private boolean failed;
    private long connectStarted;
    private String ssid = "";

    static native boolean available0();

    static native boolean startScan0();

    // The number of networks of a finished scan; -1 while the scan runs, -2 when no scan has run or it failed.
    static native int scanCount0();

    static native String scanSsid0(int index);

    static native int scanRssi0(int index);

    static native boolean scanSecure0(int index);

    // Frees the result of the scan.
    static native void scanDelete0();

    static native void begin0(String ssid, String password);

    static native void disconnect0();

    static native int status0();

    static native String connectedSsid0();

    static native String ip0();

    // Whether the board has WiFi. TangNanoJVM: never (the natives are not bound; the class is kept so
    // the TinyJVM programs compile unchanged).
    public static boolean available() {
        return false;
    }

    // The WiFi of the board, or a simulation where there is none.
    public static WifiControl create() {
        return available() ? new DeviceWifi() : new SimulatedWifi();
    }

    @Override
    protected void startScan() {
        startScan0();
    }

    @Override
    protected WifiNetwork[] scanResult() {
        int n = scanCount0();
        if (n < 0) return n == -1 ? null : new WifiNetwork[0];
        WifiNetwork[] found = new WifiNetwork[n];
        for (int i = 0; i < n; i++) found[i] = new WifiNetwork(scanSsid0(i), scanRssi0(i), scanSecure0(i));
        scanDelete0();
        return found;
    }

    @Override
    public void connect(String ssid, String password) {
        this.ssid = ssid;
        connecting = true;
        failed = false;
        connectStarted = System.currentTimeMillis();
        begin0(ssid, password);
    }

    @Override
    public void disconnect() {
        connecting = false;
        failed = false;
        disconnect0();
    }

    @Override
    public int state() {
        int status = status0();
        if (status == WL_CONNECTED) {
            connecting = false;
            return CONNECTED;
        }
        if (connecting) {
            if (status == WL_CONNECT_FAILED || status == WL_NO_SSID_AVAIL
                    || System.currentTimeMillis() - connectStarted > CONNECT_TIMEOUT_MILLIS) {
                connecting = false;
                failed = true;
                disconnect0();  // stop the retries of the core
            } else {
                return CONNECTING;
            }
        }
        return failed ? FAILED : DISCONNECTED;
    }

    @Override
    public String ssid() {
        String connected = status0() == WL_CONNECTED ? connectedSsid0() : null;
        return connected != null && !connected.isEmpty() ? connected : ssid;
    }

    @Override
    public String ip() {
        return status0() == WL_CONNECTED ? ip0() : "";
    }
}
