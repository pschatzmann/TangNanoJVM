// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package tinyjvm;

/**
 * Host JVM stand-in for tinyjvm.Audio (no sound): every write is taken at
 * once. A playback clock models the underrun counter: when samples arrive
 * after everything queued would have been played, the gap counts (from the
 * first sample after open or drain, as in the hardware).
 */
public final class Audio {
    private Audio() {}

    public static final int FIFO_WORDS = 512;
    public static final int RING_WORDS = 8192;
    private static int rate, ctrl, under;
    private static long endNs;                  // when the queued samples would end
    private static boolean armed;

    public static void open(int rate, int channels, int ringWords) { open(rate, channels); }

    public static void open(int rate, int channels) {
        if (rate <= 0 || channels < 1 || channels > 2) throw new IllegalArgumentException("audio format");
        Audio.rate = rate;
        ctrl = channels == 1 ? 3 : 1;
        armed = false;
    }

    // words queued now: advance the playback clock, count a gap
    private static void queued(int words) {
        long now = System.nanoTime(), frameNs = 1000000000L / actualRate();
        if (now > endNs) {
            if (armed) under += (int) ((now - endNs) / frameNs) + 1;
            endNs = now;
        }
        endNs += words * frameNs * (ctrl == 3 ? 2 : 1);
        armed = true;
    }

    public static boolean isOpen() { return ctrl != 0; }
    public static int sampleRate() { return rate; }
    public static int actualRate() { int n = (73285714 + 64 * rate) / (128 * rate); return 73285714 / (128 * (n < 1 ? 1 : n > 255 ? 255 : n)); }
    public static boolean put(int word) { queued(1); return true; }
    public static void play(int word) { queued(1); }
    public static int level() { return 0; }
    public static int available() { return RING_WORDS * 4; }
    public static int write(byte[] b, int off, int len) { queued(len / 4); return len; }
    public static int writeFully(byte[] b, int off, int len) { queued(len / 4); return len; }
    public static void drain() {                // waits until the queued samples would have ended
        while (System.nanoTime() < endNs) Thread.yield();
        armed = false;
    }
    public static int underruns() { return under; }
    public static void flush() {}
    public static void close() { ctrl = 0; }
}
