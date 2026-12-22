package java.util.function;

/**
 * A function that returns a long value.
 */
public interface ToLongFunction<T> {
    long applyAsLong(T value);
}
