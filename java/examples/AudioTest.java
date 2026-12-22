// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
import tinyjvm.Audio;

/**
 * Audio diagnosis (normal build only; HDMI builds have no I2S engine).
 * Cycles through segments of 5 s each and prints which one plays:
 * silence with the amplifier on, then a 440 Hz sine at several mono sample
 * rates. The rate played is the nearest audio clock / (128 n), printed too.
 * The underrun count (frames played as silence for lack of samples) is
 * printed after each segment.
 */
public class AudioTest {
    static final int[] RATES = {0, 22050, 16000, 32000, 44100, 48000, 8000};
    static final int AMPLITUDE = 12000;

    public static void main(String[] args) {
        short[] table = new short[256];
        for (int i = 0; i < 256; i++) {
            table[i] = (short) (AMPLITUDE * Math.sin(2 * Math.PI * i / 256));
        }
        for (int round = 1; ; round++) {
            for (int k = 0; k < RATES.length; k++) {
                int rate = RATES[k];
                boolean silent = rate == 0;
                if (silent) rate = 22050;
                Audio.open(rate, 1);
                char name = (char) ('A' + k);
                System.out.println(silent
                        ? "AudioTest " + round + name + ": silence, amplifier on"
                        : "AudioTest " + round + name + ": 440 Hz sine at " + rate + " Hz (plays "
                                + Audio.actualRate() + " Hz)");
                int step = silent ? 0 : (int) ((440L << 32) / Audio.actualRate());
                int phase = 0;
                int words = rate / 2 * 5;                  // 5 s, two samples per word
                for (int w = 0; w < words; w++) {
                    int s0 = silent ? 0 : table[phase >>> 24] & 0xFFFF;
                    phase += step;
                    int s1 = silent ? 0 : table[phase >>> 24] & 0xFFFF;
                    phase += step;
                    Audio.play(s0 | (s1 << 16));
                }
                Audio.drain();
                System.out.println("  underruns so far: " + Audio.underruns());
            }
        }
    }
}
