// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
import arduino.Arduino;
import tinyjvm.Io;

/** Arduino analogWrite (LED PWM, io 16), digitalWrite/Read, analogRead of a button. */
public class Pwm {
    public static void main(String[] args) {
        Arduino.analogWrite(1, 128);
        Arduino.digitalWrite(0, Arduino.HIGH);
        Arduino.analogWriteResolution(10);
        Arduino.analogWrite(2, 1023);                    // full scale -> 255
        Arduino.analogWrite(3, 100);                     // 10 bit -> 25
        Arduino.analogWrite(4, -5);
        for (int led = 0; led < 5; led++) {
            int d = Io.io(Io.LED_PWM, (led << 8) | 7);  // read back (and set 7)
            System.out.print(d + " ");
        }
        System.out.println();
        System.out.println(Arduino.digitalRead(0) + " " + Arduino.digitalRead(5) + " "
                + Arduino.analogRead(Arduino.BUTTON_S1) + " " + Io.io(Io.LEDS, 0));
    }
}
