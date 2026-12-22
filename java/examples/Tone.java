// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;

/**
 * Board demo (make JVM=1 PROG=java/examples/Tone.java prog): plays about one
 * second of a 440 Hz square wave, then a rising scale, on the I2S amplifier
 * through javax.sound.sampled (the TinyJVM sketch examples/JavaSound/Tone.java
 * with a main method).
 */
public class Tone {
    static final int RATE = 22050;

    // one block of a square wave of the given frequency, phase kept in pos
    static int square(byte[] buffer, int freq, int pos) {
        int half = RATE / (2 * freq);
        for (int frame = 0; frame < buffer.length / 2; frame++) {
            int sample = (pos++ / half) % 2 == 0 ? 6000 : -6000;
            buffer[2 * frame] = (byte) sample;
            buffer[2 * frame + 1] = (byte) (sample >> 8);
        }
        return pos;
    }

    public static void main(String[] args) throws LineUnavailableException {
        AudioFormat format = new AudioFormat((float) RATE, 16, 1, true, false);
        System.out.println("Tone: 440 Hz, then a scale");
        SourceDataLine line = AudioSystem.getSourceDataLine(format);
        line.open(format, 2048);
        line.start();
        byte[] buffer = new byte[2 * 256];
        int pos = 0;
        for (int block = 0; block < 86; block++) {        // 86 x 256 frames = 1 s
            pos = square(buffer, 440, pos);
            line.write(buffer, 0, buffer.length);
        }
        int[] scale = {262, 294, 330, 349, 392, 440, 494, 523};
        for (int i = 0; i < scale.length; i++) {
            for (int block = 0; block < 20; block++) {    // about 0.23 s per note
                pos = square(buffer, scale[i], pos);
                line.write(buffer, 0, buffer.length);
            }
        }
        line.drain();
        line.stop();
        line.close();
        System.out.println("Tone: done");
    }
}
