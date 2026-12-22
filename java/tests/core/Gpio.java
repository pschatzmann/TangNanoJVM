// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
import arduino.Arduino;
import arduino.SPI;
import arduino.SPISettings;
import arduino.Wire;

/**
 * Header GPIO, I2C and SPI against the testbench: pull-ups, loopbacks
 * GPIO 6 -> 7 and 3 -> 4 (SPI MOSI -> MISO), a 24C02-like EEPROM at 0x50
 * on GPIO 0/1.
 */
public class Gpio {
    static String hex(int v) {
        return Integer.toHexString(v);
    }

    public static void main(String[] args) {
        int out = Arduino.GPIO0 + 6, in = Arduino.GPIO0 + 7;
        Arduino.pinMode(out, Arduino.OUTPUT);
        Arduino.pinMode(in, Arduino.INPUT);
        Arduino.digitalWrite(out, Arduino.HIGH);
        int a = Arduino.digitalRead(in);
        Arduino.digitalWrite(out, Arduino.LOW);
        int b = Arduino.digitalRead(in);
        Arduino.pinMode(Arduino.GPIO0 + 10, Arduino.INPUT_PULLUP);
        Arduino.pinMode(out, Arduino.OUTPUT_OPEN_DRAIN);
        Arduino.digitalWrite(out, Arduino.HIGH);
        int c = Arduino.digitalRead(in);
        Arduino.digitalWrite(out, Arduino.LOW);
        System.out.println("gpio " + a + b + Arduino.digitalRead(Arduino.GPIO0 + 10) + c
                + Arduino.digitalRead(in));

        Wire.begin();
        Wire.setClock(400000);
        Wire.beginTransmission(0x50);
        Wire.write(0x10);                    // pointer
        Wire.write(1);
        Wire.write(2);
        Wire.write(3);
        System.out.println("write " + Wire.endTransmission());
        Wire.beginTransmission(0x50);
        Wire.write(0x0E);
        System.out.print("read " + Wire.endTransmission(false) + " " + Wire.requestFrom(0x50, 6) + ":");
        while (Wire.available() > 0) System.out.print(" " + hex(Wire.read()));
        System.out.println();
        Wire.beginTransmission(0x51);
        System.out.println("absent " + Wire.endTransmission() + " " + Wire.requestFrom(0x51, 2));

        SPI.begin();
        System.out.print("spi " + hex(SPI.transfer(0x5A)));
        SPI.setDataMode(SPI.SPI_MODE3);
        SPI.setBitOrder(SPI.LSBFIRST);
        System.out.print(" " + hex(SPI.transfer(0xC3)) + " " + hex(SPI.transfer16(0x1234)));
        byte[] buf = {1, 2, (byte) 0xFE};
        SPI.transfer(buf, 0, 3);
        System.out.println(" " + buf[0] + buf[1] + buf[2]);

        // hardware engine: 4 bytes per call, full duplex, at 13.5 MHz
        byte[] big = new byte[9];
        for (int i = 0; i < big.length; i++) big[i] = (byte) (i * 29 + 3);
        SPI.beginTransaction(new SPISettings(13500000, SPI.MSBFIRST, SPI.SPI_MODE0));
        SPI.transfer(big);
        SPI.write(big, 1, 5);
        SPI.endTransaction();
        int sum = 0;
        for (int i = 0; i < big.length; i++) sum = sum * 31 + (big[i] & 255);
        System.out.println("spi4 " + Integer.toHexString(sum) + " " + hex(SPI.transfer(0x81)));
        SPI.end();
    }
}
