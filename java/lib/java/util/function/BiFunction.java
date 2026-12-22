package java.util.function;

/**
 * A function of two arguments that returns a result.
 */
public interface BiFunction<T, U, R> {
    R apply(T t, U u);
}
