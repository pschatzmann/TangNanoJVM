package java.util;

// The Java 5 abstract methods, plus the Java 8 default methods.
/**
 * An ordered collection of elements, which can contain duplicates.
 */
public interface List<E> extends Collection<E> {
    void add(int location, E object);

    boolean add(E object);

    boolean addAll(int location, Collection<? extends E> collection);

    boolean addAll(Collection<? extends E> collection);

    void clear();

    boolean contains(Object object);

    boolean containsAll(Collection<?> collection);

    boolean equals(Object object);

    E get(int location);

    int hashCode();

    int indexOf(Object object);

    boolean isEmpty();

    Iterator<E> iterator();

    int lastIndexOf(Object object);

    ListIterator<E> listIterator();

    ListIterator<E> listIterator(int location);

    E remove(int location);

    boolean remove(Object object);

    boolean removeAll(Collection<?> collection);

    boolean retainAll(Collection<?> collection);

    E set(int location, E object);

    int size();

    List<E> subList(int start, int end);

    Object[] toArray();

    <T> T[] toArray(T[] array);

    default void sort(Comparator<? super E> c) {
        Object[] a = this.toArray();
        Arrays.sort(a, (Comparator) c);
        ListIterator<E> i = this.listIterator();
        for (Object e : a) {
            i.next();
            i.set((E) e);
        }
    }

    default void replaceAll(java.util.function.UnaryOperator<E> operator) {
        ListIterator<E> li = this.listIterator();
        while (li.hasNext()) {
            li.set(operator.apply(li.next()));
        }
    }
}
