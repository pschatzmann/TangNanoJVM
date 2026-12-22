package javax.sound.sampled;

// The PCM format of an audio stream: encoding, sample rate, bits per sample,
// channels, frame size and byte order (javax.sound.sampled.AudioFormat).
public class AudioFormat {
    public static class Encoding {
        public static final Encoding PCM_SIGNED = new Encoding("PCM_SIGNED");
        public static final Encoding PCM_UNSIGNED = new Encoding("PCM_UNSIGNED");
        public static final Encoding PCM_FLOAT = new Encoding("PCM_FLOAT");
        public static final Encoding ULAW = new Encoding("ULAW");
        public static final Encoding ALAW = new Encoding("ALAW");

        private final String name;

        public Encoding(String name) {
            this.name = name;
        }

        public boolean equals(Object obj) {
            return obj instanceof Encoding && name.equals(((Encoding) obj).name);
        }

        public int hashCode() {
            return name.hashCode();
        }

        public final String toString() {
            return name;
        }
    }

    private final Encoding encoding;
    private final float sampleRate;
    private final int sampleSizeInBits;
    private final int channels;
    private final int frameSize;
    private final float frameRate;
    private final boolean bigEndian;

    public AudioFormat(Encoding encoding, float sampleRate, int sampleSizeInBits, int channels,
                       int frameSize, float frameRate, boolean bigEndian) {
        this.encoding = encoding;
        this.sampleRate = sampleRate;
        this.sampleSizeInBits = sampleSizeInBits;
        this.channels = channels;
        this.frameSize = frameSize;
        this.frameRate = frameRate;
        this.bigEndian = bigEndian;
    }

    // A PCM format: the frame size is the sample size in bytes times the channels.
    public AudioFormat(float sampleRate, int sampleSizeInBits, int channels, boolean signed, boolean bigEndian) {
        this(signed ? Encoding.PCM_SIGNED : Encoding.PCM_UNSIGNED, sampleRate, sampleSizeInBits, channels,
                (sampleSizeInBits + 7) / 8 * channels, sampleRate, bigEndian);
    }

    public Encoding getEncoding() {
        return encoding;
    }

    public float getSampleRate() {
        return sampleRate;
    }

    public int getSampleSizeInBits() {
        return sampleSizeInBits;
    }

    public int getChannels() {
        return channels;
    }

    public int getFrameSize() {
        return frameSize;
    }

    public float getFrameRate() {
        return frameRate;
    }

    public boolean isBigEndian() {
        return bigEndian;
    }

    // Whether the two formats have the same parameters. As in the JDK, equals() is
    // identity (AudioFormat does not override it).
    public boolean matches(AudioFormat format) {
        return encoding.equals(format.encoding) && sampleRate == format.sampleRate
                && sampleSizeInBits == format.sampleSizeInBits && channels == format.channels
                && frameSize == format.frameSize && frameRate == format.frameRate
                && bigEndian == format.bigEndian;
    }

    // For example "PCM_SIGNED 44100.0 Hz, 16 bit, stereo, 4 bytes/frame, little-endian".
    public String toString() {
        StringBuilder sb = new StringBuilder();
        sb.append(encoding).append(' ');
        sb.append(sampleRate == AudioSystem.NOT_SPECIFIED ? "unknown sample rate" : sampleRate + " Hz");
        sb.append(", ");
        sb.append(sampleSizeInBits == AudioSystem.NOT_SPECIFIED ? "unknown bits per sample" : sampleSizeInBits + " bit");
        sb.append(", ");
        if (channels == 1) sb.append("mono");
        else if (channels == 2) sb.append("stereo");
        else sb.append(channels == AudioSystem.NOT_SPECIFIED ? "unknown number of channels" : channels + " channels");
        sb.append(", ");
        sb.append(frameSize == AudioSystem.NOT_SPECIFIED ? "unknown frame size" : frameSize + " bytes/frame");
        if (sampleSizeInBits > 8 && frameSize != AudioSystem.NOT_SPECIFIED) {
            sb.append(bigEndian ? ", big-endian" : ", little-endian");
        }
        return sb.toString();
    }
}
