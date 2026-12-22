package java.util;

import java.util.function.Predicate;
import java.util.stream.Stream;

// The Java 5 abstract methods, plus the Java 8 default methods.
/**
 * The root interface of the collections, a group of elements.
 */
public interface Collection<E> extends Iterable<E> {
    boolean add(E object);

    boolean addAll(Collection<? extends E> collection);

    void clear();

    boolean contains(Object object);

    boolean containsAll(Collection<?> collection);

    boolean equals(Object object);

    int hashCode();

    boolean isEmpty();

    Iterator<E> iterator();

    boolean remove(Object object);

    boolean removeAll(Collection<?> collection);

    boolean retainAll(Collection<?> collection);

    int size();

    Object[] toArray();

    <T> T[] toArray(T[] array);

    default boolean removeIf(Predicate<? super E> filter) {
        boolean removed = false;
        Iterator<E> each = iterator();
        while (each.hasNext()) {
            if (filter.test(each.next())) {
                each.remove();
                removed = true;
            }
        }
        return removed;
    }

    // A sequential stream over the elements (eager; see java.util.stream.Stream).
    default Stream<E> stream() {
        throw new UnsupportedOperationException();  // TangNanoJVM: no streams yet
    }
}
