// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// I2S_CHECK: the testbench's I2S receiver must decode what this test wrote.
import tinyjvm.Audio;

/**
 * tinyjvm.Audio: stereo words through a 64-word ring (more than the ring
 * and the FIFO hold, so play() has to wait), then mono 16-bit PCM bytes in odd-sized pieces (partial words are
 * carried between writes, an odd sample count is padded by drain()).
 */
public class AudioOut {
    static int frames, sum;

    // what the receiver counts: frames that are not silent, samples as unsigned 16 bit
    static void heard(int left, int right) {
        left &= 0xFFFF;
        right &= 0xFFFF;
        if (left != 0 || right != 0) {
            frames++;
            sum += left + right;
        }
    }

    public static void main(String[] args) {
        Audio.open(96000, 2, 64);
        for (int i = 0; i < 600; i++) {
            int left = (short) (i * 1237 - 30000), right = (short) (25000 - i * 77);
            Audio.play(right << 16 | (left & 0xFFFF));
            heard(left, right);
        }
        Audio.drain();
        System.out.println("stereo done");

        Audio.open(96000, 1);
        byte[] pcm = new byte[2 * 301];
        for (int i = 0; i < 301; i++) {
            int s = (short) (i * 333 - 20000);
            pcm[2 * i] = (byte) s;
            pcm[2 * i + 1] = (byte) (s >> 8);
            heard(s, s);
        }
        int off = 0, step = 7;
        while (off < pcm.length) {
            int n = Math.min(step, pcm.length - off);
            Audio.writeFully(pcm, off, n);
            off += n;
            step += 6;
        }
        Audio.drain();
        Audio.close();
        System.out.println("mono done");
        System.out.println("i2s " + frames + " " + sum);
    }
}
