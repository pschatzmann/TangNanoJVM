// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
import tinyjvm.Out;

/** tableswitch and lookupswitch (traps to tinyjvm.Rt). */
public class Switches {
    static int dense(int x) {
        switch (x) {
            case -1: return 10;
            case 0: return 11;
            case 1: return 12;
            case 2: return 13;
            case 3: return 14;
            case 5: return 16;
            default: return 99;
        }
    }

    static int sparse(int x) {
        switch (x) {
            case -1000000: return 1;
            case -7: return 2;
            case 3: return 3;
            case 100: return 4;
            case 4096: return 5;
            case 123456789: return 6;
            default: return 0;
        }
    }

    static int fallThrough(int x) {
        int r = 0;
        switch (x) {
            case 1: r += 1;
            case 2: r += 2;
                break;
            case 3: r += 3;
            default: r += 100;
        }
        return r;
    }

    public static void main(String[] args) {
        for (int i = -3; i <= 7; i++) Out.println(dense(i));
        int[] keys = {-1000000, -7, 0, 3, 99, 100, 4096, 123456789, Integer.MIN_VALUE, Integer.MAX_VALUE};
        for (int k : keys) Out.println(sparse(k));
        for (int i = 0; i <= 4; i++) Out.println(fallThrough(i));
    }
}
