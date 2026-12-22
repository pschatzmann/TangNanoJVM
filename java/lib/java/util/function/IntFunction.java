package java.util.function;

/**
 * A function from an int value to a result.
 */
public interface IntFunction<R> {
    R apply(int value);
}
