// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package tinyjvm;

/**
 * Audio output on the board's I2S amplifier (rtl/i2s_out.v, I/O bus 10-13,
 * 43, 44). The hardware plays 16-bit signed samples: stereo one frame per
 * word (left in bits 15:0), mono two samples per word (the first in bits
 * 15:0). That is 16-bit little-endian PCM read four bytes at a time, so
 * {@link #write} takes PCM bytes directly. Other formats are converted by the
 * caller (javax.sound.sampled does it).
 *
 * <p>The samples go into a ring buffer in SDRAM (an int[] of
 * {@link #RING_WORDS} words by default: 186 ms at 44.1 kHz stereo, 743 ms at
 * 22.05 kHz mono). The I2S engine fetches them itself in bursts into its
 * 512-word FIFO, so a garbage collection or an SD card read does not
 * interrupt the sound as long as the ring holds enough. Java only publishes
 * its write index, once per 8 words or per {@link #write} call.
 *
 * <p>The bit clock is the audio clock (73.29 MHz) divided by an integer, so
 * it has no jitter; the rate actually played is the nearest one of
 * clock / (128 n): 0.13 % off for 44.1 kHz rates, 0.6 % for 48 kHz rates
 * ({@link #actualRate}).
 *
 * <p>{@link #write} never blocks. {@link #play}, {@link #writeFully} and
 * {@link #drain} wait while the ring is full; the waiting thread gets
 * priority in the scheduler while less than half of the ring and FIFO is
 * queued
 * ({@link Rt#audioWriter}). {@link #underruns} counts the frames played as
 * silence because no sample was there.
 */
public final class Audio {
    private Audio() {}

    /** Words in the hardware FIFO (4 bytes each). */
    public static final int FIFO_WORDS = 512;
    /** Default ring size in words (4 bytes each). */
    public static final int RING_WORDS = 8192;

    private static int clock, rate, ctrl;
    private static int pend, npend;             // partial word (little-endian), bytes in it
    private static int[] ring;
    private static int k0, mask;                // ring[k0 + (index & mask)], k0: the 128-byte aligned start
    private static int wi, ri, pub;             // write index, read index (as last seen), published index
    private static int lost;                    // underruns counted before the last drain
    // false after open, drain and flush: the first PRIME words are published
    // together, so the engine does not start with a few words and run dry
    private static boolean primed;
    private static final int PRIME = 64;

    /** Starts the output: rate in Hz (8000-96000 for the MAX98357A), 1 or 2 channels. */
    public static void open(int rate, int channels) {
        open(rate, channels, RING_WORDS);
    }

    /**
     * Starts the output with a ring of ringWords words (rounded up to a power
     * of two, 32..32768). Reopening keeps the ring if it has the same size.
     */
    public static void open(int rate, int channels, int ringWords) {
        if (rate <= 0 || channels < 1 || channels > 2) throw new IllegalArgumentException("audio format");
        clock = Io.io(Io.AUDIO_CTRL, 0);        // stop and empty; answers the audio clock in Hz
        Audio.rate = rate;
        if (clock == 0) ringWords = 32;         // no I2S engine (HDMI builds): the samples are dropped
        int lg = 5;
        while (lg < 15 && (1 << lg) < ringWords) lg++;
        if (ring == null || mask != (1 << lg) - 1) {
            ring = null;
            mask = (1 << lg) - 1;
            ring = new int[mask + 1 + 32];
            int a = Rt.addr(ring) + 8;          // element 0
            k0 = ((-a) & 127) >> 2;
            Io.io(Io.AUDIO_RING, a + 4 * k0 | lg);
        }
        pend = 0;
        npend = 0;
        Io.io(Io.AUDIO_DATA, wi);               // disabled: the hardware empties the ring (ri = wi)
        ri = wi;
        pub = wi;
        primed = false;
        Io.io(Io.AUDIO_RATE, divider(rate));
        lost += Io.io(Io.AUDIO_UNDERRUNS, 1);
        ctrl = channels == 1 ? 3 : 1;
        Io.io(Io.AUDIO_CTRL, ctrl);
        // the opening thread writes: priority from the start, also when it never fills the ring
        Rt.audioWriter((mask + 1 + FIFO_WORDS) >> 1);
    }

    public static boolean isOpen() {
        return ctrl != 0;
    }

    public static int sampleRate() {
        return rate;
    }

    /** The rate played for the rate given to {@link #open}: clock / (128 n). */
    public static int actualRate() {
        return clock == 0 ? rate : clock / (128 * divider(rate));
    }

    // BCLK half period in audio clock cycles, 1..255
    private static int divider(int rate) {
        int n = (clock + 64 * rate) / (128 * rate);
        return n < 1 ? 1 : n > 255 ? 255 : n;
    }

    // publishes the write index and reads the read index
    private static void sync() {
        ri = Io.io(Io.AUDIO_DATA, wi);
        pub = wi;
        primed = true;
    }

    // free words in the ring as last seen; asks the hardware when it looks full
    private static int free() {
        int f = mask + 1 - ((wi - ri) & 0xFFFF);
        if (f == 0) {
            sync();
            f = mask + 1 - ((wi - ri) & 0xFFFF);
        }
        return f;
    }

    /** Queues one word; false when the ring is full. */
    public static boolean put(int word) {
        int w = wi, m = mask;
        if (((w - ri) & 0xFFFF) > m) {          // looks full: ask the hardware
            sync();
            if (((w - ri) & 0xFFFF) > m) return false;
        }
        ring[k0 + (w & m)] = word;
        wi = w = (w + 1) & 0xFFFF;
        if ((w & 7) == 0 && (primed || ((w - pub) & 0xFFFF) >= PRIME)) {   // 8-word groups
            ri = Io.io(Io.AUDIO_DATA, w);
            pub = w;
            primed = true;
        }
        return true;
    }

    /** Queues one word, waiting while the ring is full. */
    public static void play(int word) {
        int w = wi, m = mask;
        while (((w - ri) & 0xFFFF) > m) {       // looks full: ask the hardware, then wait
            sync();
            if (((w - ri) & 0xFFFF) <= m) break;
            waitSpace();
        }
        ring[k0 + (w & m)] = word;
        wi = w = (w + 1) & 0xFFFF;
        if ((w & 7) == 0 && (primed || ((w - pub) & 0xFFFF) >= PRIME)) {
            ri = Io.io(Io.AUDIO_DATA, w);
            pub = w;
            primed = true;
        }
    }

    /** Words queued (ring and FIFO) and not yet played. */
    public static int level() {
        return Io.io(Io.AUDIO_LEVEL, 0) + ((wi - pub) & 0xFFFF);
    }

    /** Free ring space in bytes. */
    public static int available() {
        ri = Io.io(Io.AUDIO_DATA, pub);         // reads the read index, publishes nothing new
        return (mask + 1 - ((wi - ri) & 0xFFFF)) * 4 - npend;
    }

    /**
     * Queues 16-bit little-endian PCM bytes without waiting. Returns the bytes
     * taken: fewer than len when the ring fills. A partial word is kept for
     * the next call.
     */
    public static int write(byte[] b, int off, int len) {
        int i = off, end = off + len;
        int[] r = ring;
        for (;;) {
            if (npend == 4) {
                if (free() == 0) break;
                r[k0 + (wi & mask)] = pend;
                wi = (wi + 1) & 0xFFFF;
                pend = 0;
                npend = 0;
            }
            if (npend == 0) {
                int n = (end - i) >> 2, f = free();
                if (n > f) n = f;
                for (; n > 0; n--) {
                    r[k0 + (wi & mask)] = (b[i] & 0xff) | (b[i + 1] & 0xff) << 8 | (b[i + 2] & 0xff) << 16 | b[i + 3] << 24;
                    wi = (wi + 1) & 0xFFFF;
                    i += 4;
                }
                if (end - i >= 4) break;        // the ring is full
            }
            if (i == end) break;
            pend |= (b[i++] & 0xff) << (npend << 3);
            npend++;
        }
        if (primed || ((wi - pub) & 0xFFFF) >= PRIME) sync();
        return i - off;
    }

    /** Queues all len bytes, waiting while the ring is full; returns len. */
    public static int writeFully(byte[] b, int off, int len) {
        int left = len;
        while (left > 0) {
            int n = write(b, off, left);
            off += n;
            left -= n;
            if (left > 0) waitSpace();
        }
        return len;
    }

    // sleeps until about a quarter of the ring is free; the scheduler wakes
    // this thread early when less than half of the ring and FIFO is queued
    private static void waitSpace() {
        int wordsPerSec = ctrl == 3 ? rate >> 1 : rate;
        int ms = (int) ((mask + 1L) * 250 / wordsPerSec);
        Rt.audioWriter((mask + 1 + FIFO_WORDS) >> 1);   // half the ring and the FIFO
        try {
            Thread.sleep(ms < 1 ? 1 : ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Waits until everything queued has been played (a partial word and the
     * rest of the last 8-word group are padded with silence).
     */
    public static void drain() {
        if (ctrl == 0) return;
        if (npend != 0) {
            while (!put(pend)) waitSpace();
            pend = 0;
            npend = 0;
        }
        while ((wi & 7) != 0) play(0);
        sync();
        while (level() > 0) Thread.yield();
        lost += Io.io(Io.AUDIO_UNDERRUNS, 0);  // before the silence after the end
        // the last words are still in the shifter: wait three frames
        int us = 3000000 / rate + 1, t0 = Io.io(Io.MICROS, 0);
        while (Io.io(Io.MICROS, 0) - t0 < us) Thread.yield();
        Io.io(Io.AUDIO_UNDERRUNS, 1);           // the silence after the end is no underrun
        primed = false;
    }

    /**
     * Frames played as silence because no sample was queued, since the first
     * sample after {@link #open}, not counting the silence after a
     * {@link #drain}; summed over all opens.
     */
    public static int underruns() {
        return lost + Io.io(Io.AUDIO_UNDERRUNS, 0);
    }

    /** Drops everything queued and not yet played. */
    public static void flush() {
        pend = 0;
        npend = 0;
        if (ctrl != 0) {
            Io.io(Io.AUDIO_CTRL, 0);            // empties the FIFO and the ring
            sync();
            ri = wi;
            primed = false;
            Io.io(Io.AUDIO_CTRL, ctrl);
        }
    }

    /** Stops the output at once and turns the amplifier off. */
    public static void close() {
        Io.io(Io.AUDIO_CTRL, 0);
        ctrl = 0;
        pend = 0;
        npend = 0;
        Rt.audioWriter(-1);
    }
}
