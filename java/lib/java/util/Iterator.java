package java.util;

import java.util.function.Consumer;

// The Java 5 abstract methods, plus the Java 8 default methods.
/**
 * An object that visits the elements of a collection one at a time.
 */
public interface Iterator<E> {
    boolean hasNext();

    E next();

    default void remove() {
        throw new UnsupportedOperationException("remove");
    }

    default void forEachRemaining(Consumer<? super E> action) {
        while (hasNext()) action.accept(next());
    }
}
