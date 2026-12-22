package java.util.function;

/**
 * A function that returns an int value.
 */
public interface ToIntFunction<T> {
    int applyAsInt(T value);
}
