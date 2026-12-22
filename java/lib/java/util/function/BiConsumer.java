package java.util.function;

/**
 * An operation on two arguments that returns no result.
 */
public interface BiConsumer<T, U> {
    void accept(T t, U u);
}
