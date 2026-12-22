// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
import tinyjvm.Audio;

/**
 * Scheduler priority for the audio writer: 48 kHz stereo through a 256-word
 * ring, so the ring and the FIFO last 16 ms, while four threads spin.
 * Round robin alone would leave the writer waiting for four 5 ms slices
 * (20 ms) and the sound would break up; with the priority of
 * Rt.audioWriter there are no underruns. Also checks that the underrun
 * counter does count a gap the program makes on purpose.
 */
public class AudioPriority {
    static volatile boolean stop;
    static volatile int spins;

    public static void main(String[] args) throws InterruptedException {
        Thread[] busy = new Thread[4];
        for (int i = 0; i < busy.length; i++) {
            busy[i] = new Thread(new Runnable() {
                public void run() {
                    while (!stop) spins++;
                }
            });
            busy[i].start();
        }
        Audio.open(48000, 2, 256);
        for (int i = 0; i < 4800; i++) {                // 100 ms
            Audio.play(0x10001 * ((i & 63) + 1));
        }
        Audio.drain();
        System.out.println("busy threads ran: " + (spins > 0));
        System.out.println("underruns with 4 busy threads: " + Audio.underruns());
        stop = true;
        for (int i = 0; i < busy.length; i++) busy[i].join();

        // a gap on purpose: about 2 ms without samples between two bursts
        for (int i = 0; i < 64; i++) Audio.play(0x10001);
        long t0 = System.nanoTime();
        while (System.nanoTime() - t0 < 15000000L) { }  // the FIFO runs dry
        for (int i = 0; i < 64; i++) Audio.play(0x10001);
        Audio.drain();
        Audio.close();
        System.out.println("gap counted: " + (Audio.underruns() > 0));
    }
}
