package java.util.function;

/**
 * A function of two arguments that returns an int.
 */
public interface ToIntBiFunction<T, U> {
    int applyAsInt(T t, U u);
}
