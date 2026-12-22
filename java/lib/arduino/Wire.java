// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package arduino;

import tinyjvm.Io;

/**
 * I2C master (Arduino Wire API), bit-banged in Java on two header GPIOs,
 * open drain: a line is pulled LOW by driving it or released to the weak
 * pull-up (external 4.7k pull-ups are recommended). Default SDA = GPIO 0
 * (pin 73), SCL = GPIO 1 (pin 74); setPins changes them. Supports clock
 * stretching; 100 kHz by default (setClock: the bit rate is limited by
 * the speed of the Java code, about 100-200 kHz).
 */
public final class Wire {
    private Wire() {}

    private static int sda = 1, scl = 2;          // GPIO bit masks
    private static int half = 5;                  // half clock period in us
    private static final byte[] tx = new byte[32];
    private static final byte[] rx = new byte[32];
    private static int txAddr, txn, rxn, rxp;
    private static boolean txOver;

    /** Arduino pins (Arduino.GPIO0 + n) of SDA and SCL; call before begin. */
    public static void setPins(int sdaPin, int sclPin) {
        sda = 1 << (sdaPin - Arduino.GPIO0);
        scl = 1 << (sclPin - Arduino.GPIO0);
    }

    public static void begin() {
        int m = sda | scl;
        Io.io(Io.GPIO_OUT, m << 16);              // LOW when driven
        Io.io(Io.GPIO_DIR, m << 16);              // released: idle HIGH
        rxn = rxp = 0;
    }

    public static void end() {
        Io.io(Io.GPIO_DIR, (sda | scl) << 16);
    }

    public static void setClock(int hz) {
        half = hz <= 0 ? 5 : 500000 / hz;
    }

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

    /** 0 ok, 1 data too long, 2 NACK on the address, 3 NACK on data, 5 timeout. */
    public static int endTransmission(boolean stop) {
        if (txOver) return 1;
        int r = 0;
        if (!start()) return 5;
        if (!writeByte(txAddr << 1)) r = 2;
        for (int i = 0; r == 0 && i < txn; i++) {
            if (!writeByte(tx[i] & 255)) r = 3;
        }
        if (stop || r != 0) stop();
        return r;
    }

    public static int requestFrom(int address, int quantity) {
        return requestFrom(address, quantity, true);
    }

    /** Reads up to quantity (at most 32) bytes; returns the number read. */
    public static int requestFrom(int address, int quantity, boolean stop) {
        if (quantity > rx.length) quantity = rx.length;
        rxn = rxp = 0;
        if (!start()) return 0;
        if (writeByte((address << 1) | 1)) {
            for (int i = 0; i < quantity; i++) rx[rxn++] = (byte) readByte(i + 1 < quantity);
        }
        if (stop || rxn == 0) stop();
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

    // ---------------------------------------------------------------- bit level

    private static void low(int m) {
        Io.io(Io.GPIO_DIR, (m << 16) | m);
    }

    private static void release(int m) {
        Io.io(Io.GPIO_DIR, m << 16);
    }

    private static boolean high(int m) {
        return (Io.io(Io.GPIO_IN, 0) & m) != 0;
    }

    private static void delay() {
        if (half > 1) {
            int t = Io.io(Io.MICROS, 0);
            while (Io.io(Io.MICROS, 0) - t < half) { }
        }
    }

    // SCL released and HIGH (the slave may stretch the clock); false after 10 ms
    private static boolean sclHigh() {
        release(scl);
        if (high(scl)) return true;
        int t = Io.io(Io.MICROS, 0);
        while (!high(scl)) {
            if (Io.io(Io.MICROS, 0) - t > 10000) return false;
        }
        return true;
    }

    // (repeated) START: SDA falls while SCL is high
    private static boolean start() {
        release(sda);
        delay();
        if (!sclHigh()) return false;
        delay();
        low(sda);
        delay();
        low(scl);
        return true;
    }

    // STOP: SDA rises while SCL is high
    private static void stop() {
        low(sda);
        delay();
        sclHigh();
        delay();
        release(sda);
        delay();
    }

    private static void writeBit(boolean b) {
        if (b) release(sda);
        else low(sda);
        delay();
        sclHigh();
        delay();
        low(scl);
    }

    private static boolean readBit() {
        release(sda);
        delay();
        sclHigh();
        delay();
        boolean b = high(sda);
        low(scl);
        return b;
    }

    // true if the slave acknowledged
    private static boolean writeByte(int v) {
        for (int i = 7; i >= 0; i--) writeBit(((v >> i) & 1) != 0);
        return !readBit();
    }

    private static int readByte(boolean ack) {
        int v = 0;
        for (int i = 0; i < 8; i++) v = (v << 1) | (readBit() ? 1 : 0);
        writeBit(!ack);
        return v;
    }
}
