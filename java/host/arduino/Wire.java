// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package arduino;

/**
 * Host JVM stand-in for arduino.Wire: the I2C EEPROM model of
 * sim/tb_core.v (24C02 at 0x50, byte i initially i ^ 0xA5).
 */
public final class Wire {
    private Wire() {}

    private static final byte[] mem = new byte[256];
    private static int ptr;
    private static final byte[] tx = new byte[32];
    private static final byte[] rx = new byte[32];
    private static int txAddr, txn, rxn, rxp;
    private static boolean txOver;

    static {
        for (int i = 0; i < 256; i++) mem[i] = (byte) (i ^ 0xA5);
    }

    public static void setPins(int sdaPin, int sclPin) {}

    public static void begin() {}

    public static void end() {}

    public static void setClock(int hz) {}

    public static void beginTransmission(int address) {
        txAddr = address;
        txn = 0;
        txOver = false;
    }

    public static int write(int value) {
        if (txn == tx.length) {
            txOver = true;
            return 0;
        }
        tx[txn++] = (byte) value;
        return 1;
    }

    public static int write(byte[] b, int off, int len) {
        int n = 0;
        while (n < len && write(b[off + n]) == 1) n++;
        return n;
    }

    public static int endTransmission() {
        return endTransmission(true);
    }

    public static int endTransmission(boolean stop) {
        if (txOver) return 1;
        if (txAddr != 0x50) return 2;
        for (int i = 0; i < txn; i++) {
            if (i == 0) ptr = tx[0] & 255;
            else mem[ptr++ & 255] = tx[i];
        }
        return 0;
    }

    public static int requestFrom(int address, int quantity) {
        return requestFrom(address, quantity, true);
    }

    public static int requestFrom(int address, int quantity, boolean stop) {
        if (quantity > rx.length) quantity = rx.length;
        rxn = rxp = 0;
        if (address != 0x50) return 0;
        while (rxn < quantity) rx[rxn++] = mem[ptr++ & 255];
        return rxn;
    }

    public static int available() {
        return rxn - rxp;
    }

    public static int read() {
        return rxp < rxn ? rx[rxp++] & 255 : -1;
    }

    public static int peek() {
        return rxp < rxn ? rx[rxp] & 255 : -1;
    }
}
