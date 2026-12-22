// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// I2S_CHECK: the testbench's I2S receiver must decode what this test wrote.
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;

/**
 * javax.sound.sampled on the I2S output: 8-bit unsigned mono and 16-bit
 * big-endian stereo, both converted to the hardware's 16-bit little-endian
 * PCM by SoundNative; an unsupported rate is refused.
 */
public class SoundOut {
    static int frames, sum;

    static void heard(int left, int right) {
        left &= 0xFFFF;
        right &= 0xFFFF;
        if (left != 0 || right != 0) {
            frames++;
            sum += left + right;
        }
    }

    public static void main(String[] args) throws LineUnavailableException {
        AudioFormat f8 = new AudioFormat(96000f, 8, 1, false, false);
        System.out.println(f8);
        SourceDataLine line = AudioSystem.getSourceDataLine(f8);
        line.open(f8, 1024);
        line.start();
        byte[] b = new byte[333];
        for (int i = 0; i < b.length; i++) {
            b[i] = (byte) (i * 7 + 1);                  // unsigned: 128 is silence
            int s = ((b[i] ^ 0x80) & 0xFF) << 8;
            heard(s, s);
        }
        line.write(b, 0, b.length);
        line.drain();
        line.close();

        AudioFormat f16 = new AudioFormat(96000f, 16, 2, true, true);
        System.out.println(f16);
        line = AudioSystem.getSourceDataLine(f16);
        line.open(f16);
        byte[] w = new byte[4 * 200];
        for (int i = 0; i < 200; i++) {
            int l = (short) (i * 301 - 9000), r = (short) (i * -97 + 4000);
            w[4 * i] = (byte) (l >> 8);
            w[4 * i + 1] = (byte) l;
            w[4 * i + 2] = (byte) (r >> 8);
            w[4 * i + 3] = (byte) r;
            heard(l, r);
        }
        line.write(w, 0, w.length);
        line.drain();
        line.close();

        try {
            AudioFormat slow = new AudioFormat(4000f, 16, 1, true, false);
            AudioSystem.getSourceDataLine(slow).open(slow);
            System.out.println("4000 Hz accepted");
        } catch (LineUnavailableException e) {
            System.out.println("4000 Hz: " + e.getMessage());
        }
        System.out.println("i2s " + frames + " " + sum);
    }
}
