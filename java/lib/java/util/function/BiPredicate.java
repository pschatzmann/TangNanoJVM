package java.util.function;

/**
 * A test on two arguments, returning true or false.
 */
public interface BiPredicate<T, U> {
    boolean test(T t, U u);
}
