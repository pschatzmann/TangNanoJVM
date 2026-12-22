// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
import arduino.Arduino;

/**
 * Board demo (make JVM=1 PROG=java/examples/Blink.java prog): a thread
 * blinks LED 0 twice a second while main shows button S1 on LED 1 and
 * prints the number of presses.
 */
public class Blink {
    public static void main(String[] args) {
        Thread blinker = new Thread(new Runnable() {
            public void run() {
                for (;;) {
                    Arduino.digitalWrite(Arduino.LED_BUILTIN, Arduino.HIGH);
                    Arduino.delay(250);
                    Arduino.digitalWrite(Arduino.LED_BUILTIN, Arduino.LOW);
                    Arduino.delay(250);
                }
            }
        });
        blinker.setDaemon(true);
        blinker.start();
        int presses = 0, last = Arduino.LOW;
        System.out.println("Blink: press S1");
        for (;;) {
            int b = Arduino.digitalRead(Arduino.BUTTON_S1);
            Arduino.digitalWrite(1, b);
            if (b == Arduino.HIGH && last == Arduino.LOW) System.out.println("pressed " + ++presses);
            last = b;
            Arduino.delay(10);
        }
    }
}
