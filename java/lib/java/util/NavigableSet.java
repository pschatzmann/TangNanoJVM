package java.util;

// A sorted set with navigation: the elements closest to a value. Built on SortedSet
// (headSet, tailSet and the first and last elements); range views that return a set
// are copies.
/**
 * A sorted set with methods that find the closest elements to a given value.
 */
public interface NavigableSet<E> extends SortedSet<E> {

    default E lower(E e) {
        SortedSet<E> head = headSet(e);
        return head.isEmpty() ? null : head.last();
    }

    default E floor(E e) {
        return contains(e) ? e : lower(e);
    }

    default E ceiling(E e) {
        if (contains(e)) return e;
        SortedSet<E> tail = tailSet(e);
        return tail.isEmpty() ? null : tail.first();
    }

    default E higher(E e) {
        for (E x : tailSet(e)) {
            if (NavigableMap.compare(comparator(), x, e) > 0) return x;
        }
        return null;
    }

    default E pollFirst() {
        if (isEmpty()) return null;
        E e = first();
        remove(e);
        return e;
    }

    default E pollLast() {
        if (isEmpty()) return null;
        E e = last();
        remove(e);
        return e;
    }

    default NavigableSet<E> descendingSet() {
        TreeSet<E> reversed = new TreeSet<E>(Collections.reverseOrder(comparator()));
        reversed.addAll(this);
        return reversed;
    }

    default Iterator<E> descendingIterator() {
        return descendingSet().iterator();
    }

    default NavigableSet<E> subSet(E fromElement, boolean fromInclusive, E toElement, boolean toInclusive) {
        Comparator<? super E> c = comparator();
        TreeSet<E> out = new TreeSet<E>(c);
        for (E x : tailSet(fromElement)) {
            int low = NavigableMap.compare(c, x, fromElement);
            if (low == 0 && !fromInclusive) continue;
            int high = NavigableMap.compare(c, x, toElement);
            if (high > 0 || (high == 0 && !toInclusive)) break;
            out.add(x);
        }
        return out;
    }

    default NavigableSet<E> headSet(E toElement, boolean inclusive) {
        Comparator<? super E> c = comparator();
        TreeSet<E> out = new TreeSet<E>(c);
        for (E x : this) {
            int high = NavigableMap.compare(c, x, toElement);
            if (high > 0 || (high == 0 && !inclusive)) break;
            out.add(x);
        }
        return out;
    }

    default NavigableSet<E> tailSet(E fromElement, boolean inclusive) {
        Comparator<? super E> c = comparator();
        TreeSet<E> out = new TreeSet<E>(c);
        for (E x : tailSet(fromElement)) {
            if (NavigableMap.compare(c, x, fromElement) == 0 && !inclusive) continue;
            out.add(x);
        }
        return out;
    }
}
