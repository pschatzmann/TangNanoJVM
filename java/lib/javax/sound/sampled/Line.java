package javax.sound.sampled;

public interface Line {
    void open() throws LineUnavailableException;

    void close();

    boolean isOpen();
}
