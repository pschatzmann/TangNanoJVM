// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
import tinyjvm.Audio;

/**
 * Audio test (normal build only; HDMI builds have no I2S engine): plays a
 * continuous 440 Hz sine tone, 22.05 kHz mono, on the I2S amplifier until
 * reset. Prints the samples queued and the underruns once a second.
 */
public class SineTone {
    static final int RATE = 22050;
    static final int FREQ = 440;
    static final int AMPLITUDE = 12000;

    public static void main(String[] args) {
        // one period of a sine, 256 entries, computed once
        short[] table = new short[256];
        for (int i = 0; i < 256; i++) {
            table[i] = (short) (AMPLITUDE * Math.sin(2 * Math.PI * i / 256));
        }
        // 32-bit phase accumulator: the top 8 bits index the table
        int step = (int) (((long) FREQ << 32) / RATE);
        int phase = 0;

        Audio.open(RATE, 1);
        System.out.println("SineTone: " + FREQ + " Hz, " + RATE + " Hz mono");
        int words = 0;
        for (int second = 0; ; ) {
            int s0 = table[phase >>> 24] & 0xFFFF;
            phase += step;
            int s1 = table[phase >>> 24] & 0xFFFF;
            phase += step;
            Audio.play(s0 | (s1 << 16));       // mono: two samples per word
            if (++words == RATE / 2) {           // one second
                words = 0;
                System.out.println("SineTone: " + (++second) + " s, queued "
                        + Audio.level() + ", underruns " + Audio.underruns());
            }
        }
    }
}
