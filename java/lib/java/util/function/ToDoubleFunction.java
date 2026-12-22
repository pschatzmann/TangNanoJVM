package java.util.function;

/**
 * A function that returns a double value.
 */
public interface ToDoubleFunction<T> {
    double applyAsDouble(T value);
}
