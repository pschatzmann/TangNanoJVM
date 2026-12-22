package javax.sound.sampled;

// The SourceDataLine of AudioSystem.getSourceDataLine: writes go to the native sink.
final class SourceLine implements SourceDataLine {
    private final AudioFormat format;
    private int bufferSize;
    private boolean open;
    private boolean running;

    SourceLine(AudioFormat format) {
        this.format = format;
    }

    public void open(AudioFormat format, int bufferSize) throws LineUnavailableException {
        if (open) throw new IllegalStateException("line is already open");
        if (bufferSize <= 0) throw new IllegalArgumentException("buffer size must be positive");
        SoundNative.open(format.getSampleRate(), format.getSampleSizeInBits(), format.getChannels(),
                AudioFormat.Encoding.PCM_SIGNED.equals(format.getEncoding()), format.isBigEndian());
        this.bufferSize = bufferSize;
        open = true;
    }

    public void open(AudioFormat format) throws LineUnavailableException {
        open(format, 8192);
    }

    public void open() throws LineUnavailableException {
        open(format);
    }

    public void close() {
        if (open) {
            SoundNative.close();
            open = false;
            running = false;
        }
    }

    public boolean isOpen() {
        return open;
    }

    public int write(byte[] b, int off, int len) {
        if (!open) throw new IllegalStateException("line is not open");
        if (off < 0 || len < 0 || off + len > b.length) throw new IndexOutOfBoundsException();
        return SoundNative.write(b, off, len);
    }

    public void drain() {
        if (open) SoundNative.drain();
    }

    public void flush() {
        if (open) SoundNative.flush();
    }

    public void start() {
        if (!open) throw new IllegalStateException("line is not open");
        running = true;
    }

    public void stop() {
        running = false;
    }

    public boolean isRunning() {
        return running;
    }

    public boolean isActive() {
        return running;
    }

    public AudioFormat getFormat() {
        return format;
    }

    public int getBufferSize() {
        return bufferSize;
    }

    public int available() {
        return open ? SoundNative.free() : 0;
    }
}
