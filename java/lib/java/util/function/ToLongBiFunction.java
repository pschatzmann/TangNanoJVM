package java.util.function;

/**
 * A function of two arguments that returns a long.
 */
public interface ToLongBiFunction<T, U> {
    long applyAsLong(T t, U u);
}
