// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package arduino;

import tinyjvm.Io;

/**
 * The Arduino API of the TinyJVM class library for the Tang Nano 20K, in
 * Java on the I/O bus (tinyjvm.Io). Pins: 0-5 are the six on-board LEDs
 * (LED_BUILTIN = 0; output only), 6 and 7 the buttons S1 and S2 (input
 * only; HIGH while pressed), 8-23 the header GPIOs 0-15 (pins 73 74 75 77
 * 27 28 25 26 29 30 31 76 42 41 48 49; weak pull-ups, so INPUT reads HIGH
 * when nothing drives it; OUTPUT_OPEN_DRAIN drives LOW or releases). I2C
 * (class Wire) is bit-banged on GPIOs; SPI (class SPI) uses the hardware engine. analogWrite dims a LED by hardware PWM
 * (8 bits). The board has no ADC: analogRead of a button gives 0 or full
 * scale, of any other pin 0. delay lets other threads run. Serial input
 * and output: class Serial.
 */
public final class Arduino {
    private Arduino() {}

    public static final int INPUT = 0;
    public static final int OUTPUT = 1;
    public static final int INPUT_PULLUP = 2;
    public static final int OUTPUT_OPEN_DRAIN = 3;
    public static final int LOW = 0;
    public static final int HIGH = 1;
    public static final int LED_BUILTIN = 0;
    public static final int BUTTON_S1 = 6;
    public static final int BUTTON_S2 = 7;
    /** Arduino pin of header GPIO 0 (GPIO n: GPIO0 + n). */
    public static final int GPIO0 = 8;

    private static int openDrain;            // GPIOs in OUTPUT_OPEN_DRAIN mode

    private static int leds;                 // the LED register (io 8 is written whole)
    private static int writeBits = 8, readBits = 10;

    public static void pinMode(int pin, int mode) {
        if (pin < 0 || pin > GPIO0 + 15) throw new IllegalArgumentException("pin " + pin);
        if (pin < GPIO0) return;
        int b = 1 << (pin - GPIO0);
        if (mode == OUTPUT_OPEN_DRAIN) {
            openDrain |= b;
            Io.io(Io.GPIO_OUT, b << 16);                 // low when driven
            Io.io(Io.GPIO_DIR, b << 16);                 // released
        } else {
            openDrain &= ~b;
            Io.io(Io.GPIO_DIR, (b << 16) | (mode == OUTPUT ? b : 0));
        }
    }

    public static void digitalWrite(int pin, int value) {
        if (pin >= GPIO0 && pin <= GPIO0 + 15) {
            int b = 1 << (pin - GPIO0);
            if ((openDrain & b) != 0) Io.io(Io.GPIO_DIR, (b << 16) | (value == LOW ? b : 0));
            else Io.io(Io.GPIO_OUT, (b << 16) | (value != LOW ? b : 0));
            return;
        }
        if (pin < 0 || pin > 5) return;
        duty(pin, value != LOW ? 255 : 0);
    }

    public static int digitalRead(int pin) {
        if (pin >= GPIO0 && pin <= GPIO0 + 15) return (Io.io(Io.GPIO_IN, 0) >> (pin - GPIO0)) & 1;
        if (pin >= 0 && pin <= 5) return (leds >> pin) & 1;
        if (pin == BUTTON_S1 || pin == BUTTON_S2) return (Io.io(Io.BUTTONS, 0) >> (pin - BUTTON_S1)) & 1;
        return LOW;
    }

    public static int ledBuiltin() {
        return LED_BUILTIN;
    }

    // LED pin to duty (0-255) through io 16; leds keeps which are not off
    private static void duty(int pin, int d) {
        if (d != 0) leds |= 1 << pin;
        else leds &= ~(1 << pin);
        Io.io(Io.LED_PWM, (pin << 8) | d);
    }

    /** No ADC on the board: a button reads 0 or full scale, other pins 0. */
    public static int analogRead(int pin) {
        return pin == BUTTON_S1 || pin == BUTTON_S2 ? digitalRead(pin) * ((1 << readBits) - 1) : 0;
    }

    /** LED brightness by PWM: value in the analogWriteResolution range (default 0-255). */
    public static void analogWrite(int pin, int value) {
        if (pin < 0 || pin > 5) return;
        int max = (1 << writeBits) - 1;
        if (value <= 0) value = 0;
        else if (value >= max) value = 255;
        else value = writeBits >= 8 ? value >> (writeBits - 8) : value << (8 - writeBits);
        duty(pin, value);
    }

    public static void analogReadResolution(int bits) {
        if (bits > 0 && bits <= 16) readBits = bits;
    }

    public static void analogWriteResolution(int bits) {
        if (bits > 0 && bits <= 16) writeBits = bits;
    }

    /** Pauses the calling thread; other threads run meanwhile. */
    public static void delay(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    public static void delayMicroseconds(int micros) {
        int end = Io.io(Io.MICROS, 0) + micros;
        while (Io.io(Io.MICROS, 0) - end < 0) {
            // busy wait: too short for a thread switch
        }
    }

    /** Microseconds since start (System.nanoTime / 1000). */
    public static long micros() {
        return System.nanoTime() / 1000;
    }

    public static long millis() {
        return micros() / 1000;
    }

    /** Scales x from [inMin, inMax] to [outMin, outMax]. */
    public static long map(long x, long inMin, long inMax, long outMin, long outMax) {
        return (x - inMin) * (outMax - outMin) / (inMax - inMin) + outMin;
    }

    public static long constrain(long x, long low, long high) {
        return x < low ? low : (x > high ? high : x);
    }
}
