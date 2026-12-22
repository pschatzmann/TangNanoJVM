package java.util.function;

/**
 * An operation on two long values, returning a long.
 */
public interface LongBinaryOperator {
    long applyAsLong(long left, long right);
}
