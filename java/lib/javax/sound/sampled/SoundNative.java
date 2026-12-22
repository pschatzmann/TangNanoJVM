package javax.sound.sampled;

import tinyjvm.Audio;

// The audio sink of TangNanoJVM: the board's I2S amplifier through tinyjvm.Audio
// (in the TinyJVM library this class has native methods; here it is Java).
// One line at a time. The hardware plays 16-bit signed little-endian PCM, mono
// or stereo; 8-bit, unsigned and big-endian PCM are converted here.
final class SoundNative {
    private SoundNative() {}

    private static boolean wide, signed, bigEndian;
    private static byte[] tmp;
    private static long written;

    // Whether an audio sink is installed.
    static boolean available() {
        return true;
    }

    // Opens the sink for this PCM format; throws LineUnavailableException when the
    // hardware cannot play it, or when a line is already open.
    static void open(float sampleRate, int bits, int channels, boolean signed, boolean bigEndian)
            throws LineUnavailableException {
        if (Audio.isOpen()) throw new LineUnavailableException("a line is already open");
        int rate = (int) sampleRate;
        if (rate < 8000 || rate > 96000 || (bits != 8 && bits != 16) || channels < 1 || channels > 2) {
            throw new LineUnavailableException("unsupported format");
        }
        wide = bits == 16;
        SoundNative.signed = signed;
        SoundNative.bigEndian = bigEndian;
        if (tmp == null) tmp = new byte[256];
        Audio.open(rate, channels);
    }

    // Writes len bytes to the open sink (waiting while the FIFO is full); returns len.
    static int write(byte[] b, int off, int len) {
        written += len;
        if (wide && signed && !bigEndian) return Audio.writeFully(b, off, len);
        byte[] t = tmp;
        int left = len;
        while (left > 0) {
            int n = 0;
            if (wide) {                         // 16 bit: swap bytes and/or flip the sign
                int flip = signed ? 0 : 0x80;
                int hiAt = bigEndian ? 0 : 1;
                while (n < t.length && left >= 2) {
                    t[n] = b[off + 1 - hiAt];
                    t[n + 1] = (byte) (b[off + hiAt] ^ flip);
                    n += 2;
                    off += 2;
                    left -= 2;
                }
                if (n == 0) break;              // an odd byte at the end is dropped
            } else {                            // 8 bit: becomes the high byte
                int flip = signed ? 0 : 0x80;
                while (n < t.length && left > 0) {
                    t[n] = 0;
                    t[n + 1] = (byte) (b[off++] ^ flip);
                    n += 2;
                    left--;
                }
            }
            Audio.writeFully(t, 0, n);
        }
        return len;
    }

    // Plays what is queued.
    static void drain() {
        Audio.drain();
    }

    // Drops what is queued.
    static void flush() {
        Audio.flush();
    }

    // Free space in bytes of the line's format.
    static int free() {
        int n = Audio.available();
        return wide ? n : n / 2;
    }

    static void close() {
        Audio.close();
    }

    // Total bytes written through this VM (for tests).
    static long bytesWritten() {
        return written;
    }
}
