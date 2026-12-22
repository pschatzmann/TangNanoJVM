package java.util.function;

/**
 * A function from a double value to a result.
 */
public interface DoubleFunction<R> {
    R apply(double value);
}
