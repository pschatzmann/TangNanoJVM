package javax.sound.sampled;

// Access to the audio lines of the device. A line is a SourceDataLine: PCM
// samples written to it are played by the audio sink (see Audio.h): the I2S output
// of an arduino-audio-tools stream on devices, or a null sink on the host.
public class AudioSystem {
    public static final int NOT_SPECIFIED = -1;

    private AudioSystem() {}

    public static SourceDataLine getSourceDataLine(AudioFormat format) throws LineUnavailableException {
        if (format == null) throw new NullPointerException("format");
        if (!SoundNative.available()) {
            throw new LineUnavailableException("no audio output on this platform");
        }
        if (!AudioFormat.Encoding.PCM_SIGNED.equals(format.getEncoding())
                && !AudioFormat.Encoding.PCM_UNSIGNED.equals(format.getEncoding())) {
            throw new IllegalArgumentException("unsupported format: " + format);
        }
        return new SourceLine(format);
    }
}
