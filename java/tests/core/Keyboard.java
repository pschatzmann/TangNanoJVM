// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
import tinyjvm.Hid;
import tinyjvm.Io;

/**
 * USB keyboard and mouse through the CH9350 receiver (rtl/km_rx.v): the
 * testbench's model sends these state-2 frames on GPIO 8.
 * Shift+h, i, right Shift+1, Caps Lock a Caps Lock, Ctrl+c, a and b together
 * (then a released), Up, Enter; then mouse moves (clamped at 0 and 479), a
 * left click and one wheel step.
 */
// KM_IN: 57AB01 0200 0B0000000000 57AB01 0000 000000000000
// KM_IN: 57AB01 0000 0C0000000000 57AB01 0000 000000000000
// KM_IN: 57AB01 2000 1E0000000000 57AB01 0000 000000000000
// KM_IN: 57AB01 0000 390000000000 57AB01 0000 000000000000
// KM_IN: 57AB01 0000 040000000000 57AB01 0000 000000000000
// KM_IN: 57AB01 0000 390000000000 57AB01 0000 000000000000
// KM_IN: 57AB01 0100 060000000000 57AB01 0000 000000000000
// KM_IN: 12 57 57AB01 0000 040500000000 57AB01 0000 050000000000 57AB01 0000 000000000000
// KM_IN: 57AB01 0000 520000000000 57AB01 0000 000000000000
// KM_IN: 57AB01 0000 280000000000 57AB01 0000 000000000000
// KM_IN: 57AB02 00 64 32 00  57AB02 00 88 00 00
// KM_IN: 57AB02 00 7F 7F 00  57AB02 00 7F 7F 00  57AB02 00 7F 7F 00  57AB02 00 7F 7F 00
// KM_IN: 57AB02 01 00 00 00  57AB02 00 00 00 00  57AB02 00 00 00 01
public class Keyboard {
    public static void main(String[] args) {
        Hid.begin(8);
        int t0 = Io.io(Io.MICROS, 0);
        StringBuilder sb = new StringBuilder();
        int n = 0;
        while (n < 9 && Io.io(Io.MICROS, 0) - t0 < 2000000) {
            int c = Hid.read();
            if (c < 0) continue;
            sb.append(' ').append(Integer.toHexString(c));
            n++;
        }
        System.out.println("keys" + sb);

        int clicks = 0, wheel = 0;
        while ((clicks == 0 || wheel == 0) && Io.io(Io.MICROS, 0) - t0 < 4000000) {
            clicks += Hid.clicks();
            wheel += Hid.wheel();
        }
        System.out.println("mouse " + Hid.mouseX() + "," + Hid.mouseY() + " buttons " + Hid.buttons()
                + " clicks " + clicks + " wheel " + wheel);
        Hid.moveTo(5, 6);
        System.out.println("warp " + Hid.mouseX() + "," + Hid.mouseY());

        // layouts (the mapping alone)
        Hid.setLayout(Hid.DE);
        int[][] k = {{0x1C, 0}, {0x1D, 2}, {0x14, 0x40}, {0x24, 0x40}, {0x2F, 0}, {0x1F, 2}, {0x64, 2}, {0x38, 2}};
        StringBuilder de = new StringBuilder("de");
        for (int i = 0; i < k.length; i++) de.append(' ').append(Integer.toHexString(Hid.code(k[i][0], k[i][1])));
        System.out.println(de);
        Hid.setLayout(Hid.US);
        System.out.println("us " + (char) Hid.code(0x1C, 0) + (char) Hid.code(0x34, 2) + (char) Hid.code(0x35, 0));
        Hid.end();
    }
}
