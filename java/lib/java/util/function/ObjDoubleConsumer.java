package java.util.function;

/**
 * An operation on an object and a double that returns no result.
 */
public interface ObjDoubleConsumer<T> {
    void accept(T t, double value);
}
