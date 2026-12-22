package java.util;

// A double-ended queue in a circular array (not thread-safe).
/**
 * A resizable array that can be used as a queue or a stack at both ends.
 */
public class ArrayDeque<E> extends AbstractCollection<E> implements Deque<E> {
    private Object[] elements;
    private int head;
    private int size;

    public ArrayDeque() {
        this(16);
    }

    public ArrayDeque(int numElements) {
        elements = new Object[Math.max(numElements, 1)];
    }

    public ArrayDeque(Collection<? extends E> c) {
        this(c.size());
        for (E e : c) addLast(e);
    }

    private void grow() {
        Object[] bigger = new Object[elements.length * 2];
        for (int i = 0; i < size; i++) bigger[i] = elements[(head + i) % elements.length];
        elements = bigger;
        head = 0;
    }

    public void addFirst(E e) {
        if (e == null) throw new NullPointerException();
        if (size == elements.length) grow();
        head = (head - 1 + elements.length) % elements.length;
        elements[head] = e;
        size++;
    }

    public void addLast(E e) {
        if (e == null) throw new NullPointerException();
        if (size == elements.length) grow();
        elements[(head + size) % elements.length] = e;
        size++;
    }

    public boolean offerFirst(E e) { addFirst(e); return true; }

    public boolean offerLast(E e) { addLast(e); return true; }

    public E removeFirst() {
        E e = pollFirst();
        if (e == null) throw new NoSuchElementException();
        return e;
    }

    public E removeLast() {
        E e = pollLast();
        if (e == null) throw new NoSuchElementException();
        return e;
    }

    @SuppressWarnings("unchecked")
    public E pollFirst() {
        if (size == 0) return null;
        E e = (E) elements[head];
        elements[head] = null;
        head = (head + 1) % elements.length;
        size--;
        return e;
    }

    @SuppressWarnings("unchecked")
    public E pollLast() {
        if (size == 0) return null;
        int last = (head + size - 1) % elements.length;
        E e = (E) elements[last];
        elements[last] = null;
        size--;
        return e;
    }

    public E getFirst() {
        E e = peekFirst();
        if (e == null) throw new NoSuchElementException();
        return e;
    }

    public E getLast() {
        E e = peekLast();
        if (e == null) throw new NoSuchElementException();
        return e;
    }

    @SuppressWarnings("unchecked")
    public E peekFirst() {
        return size == 0 ? null : (E) elements[head];
    }

    @SuppressWarnings("unchecked")
    public E peekLast() {
        return size == 0 ? null : (E) elements[(head + size - 1) % elements.length];
    }

    public boolean add(E e) { addLast(e); return true; }

    public boolean offer(E e) { addLast(e); return true; }

    public E remove() { return removeFirst(); }

    public E poll() { return pollFirst(); }

    public E element() { return getFirst(); }

    public E peek() { return peekFirst(); }

    public void push(E e) { addFirst(e); }

    public E pop() { return removeFirst(); }

    public int size() { return size; }

    public void clear() {
        for (int i = 0; i < elements.length; i++) elements[i] = null;
        head = 0;
        size = 0;
    }

    @SuppressWarnings("unchecked")
    public E get(int index) {
        return (E) elements[(head + index) % elements.length];
    }

    public Iterator<E> iterator() {
        return new Iterator<E>() {
            private int next = 0;

            public boolean hasNext() { return next < size; }

            public E next() {
                if (next >= size) throw new NoSuchElementException();
                return get(next++);
            }

            public void remove() {
                throw new UnsupportedOperationException();
            }
        };
    }
}
