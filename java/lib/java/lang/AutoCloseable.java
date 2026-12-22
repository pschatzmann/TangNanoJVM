package java.lang;

// Java 7: resources closed by try-with-resources.
/**
 * An object that can be closed and released, for use in try-with-resources.
 */
public interface AutoCloseable {
    void close() throws Exception;
}
