package java.util.function;

/**
 * A function from a long value to a result.
 */
public interface LongFunction<R> {
    R apply(long value);
}
