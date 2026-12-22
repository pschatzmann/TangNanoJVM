// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package java.util;

/**
 * Compact runtime-library version of the common algorithms and wrappers.
 * The synchronized wrappers return the collection itself (one thread);
 * the unmodifiable wrappers are read-only views.
 */
public final class Collections {
    private Collections() {}

    @SuppressWarnings("rawtypes")
    public static final List EMPTY_LIST = new Empty();
    @SuppressWarnings("rawtypes")
    public static final Set EMPTY_SET = new UnmodifiableSet<Object>(new HashSet<Object>(1));
    @SuppressWarnings("rawtypes")
    public static final Map EMPTY_MAP = new UnmodifiableMap<Object, Object>(new HashMap<Object, Object>(1));

    @SuppressWarnings("unchecked")
    public static <T> List<T> emptyList() {
        return EMPTY_LIST;
    }

    @SuppressWarnings("unchecked")
    public static <T> Set<T> emptySet() {
        return EMPTY_SET;
    }

    @SuppressWarnings("unchecked")
    public static <K, V> Map<K, V> emptyMap() {
        return EMPTY_MAP;
    }

    public static <T> Iterator<T> emptyIterator() {
        return Collections.<T>emptyList().iterator();
    }

    private static final class Empty extends AbstractList<Object> implements RandomAccess {
        public int size() {
            return 0;
        }

        public Object get(int i) {
            throw new IndexOutOfBoundsException("Index: " + i);
        }
    }

    // ---------------------------------------------------------------- algorithms

    public static <T extends Comparable<? super T>> void sort(List<T> list) {
        sort(list, null);
    }

    @SuppressWarnings("unchecked")
    public static <T> void sort(List<T> list, Comparator<? super T> c) {
        Object[] a = list.toArray();
        Arrays.sort(a, (Comparator<Object>) c);
        ListIterator<T> it = list.listIterator();
        for (int i = 0; i < a.length; i++) {
            it.next();
            it.set((T) a[i]);
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static <T> int binarySearch(List<? extends T> list, T key, Comparator<? super T> c) {
        int lo = 0, hi = list.size() - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            int r = Arrays.cmp(list.get(mid), key, (Comparator) c);
            if (r < 0) lo = mid + 1;
            else if (r > 0) hi = mid - 1;
            else return mid;
        }
        return -(lo + 1);
    }

    public static <T> int binarySearch(List<? extends Comparable<? super T>> list, T key) {
        return binarySearch(list, key, null);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static void reverse(List<?> list) {
        List l = list;
        for (int i = 0, j = l.size() - 1; i < j; i++, j--) l.set(i, l.set(j, l.get(i)));
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static void swap(List<?> list, int i, int j) {
        List l = list;
        l.set(i, l.set(j, l.get(i)));
    }

    public static void shuffle(List<?> list) {
        shuffle(list, new Random());
    }

    public static void shuffle(List<?> list, Random rnd) {
        for (int i = list.size(); i > 1; i--) swap(list, i - 1, rnd.nextInt(i));
    }

    public static <T> void fill(List<? super T> list, T v) {
        for (int i = 0; i < list.size(); i++) list.set(i, v);
    }

    public static <T> boolean addAll(Collection<? super T> c, T... elements) {
        boolean changed = false;
        for (int i = 0; i < elements.length; i++) changed |= c.add(elements[i]);
        return changed;
    }

    public static int frequency(Collection<?> c, Object o) {
        int n = 0;
        for (Object e : c) {
            if (o == null ? e == null : o.equals(e)) n++;
        }
        return n;
    }

    public static <T extends Object & Comparable<? super T>> T max(Collection<? extends T> c) {
        return max(c, null);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static <T> T max(Collection<? extends T> c, Comparator<? super T> cmp) {
        Iterator<? extends T> it = c.iterator();
        T best = it.next();
        while (it.hasNext()) {
            T e = it.next();
            if (Arrays.cmp(e, best, (Comparator) cmp) > 0) best = e;
        }
        return best;
    }

    public static <T extends Object & Comparable<? super T>> T min(Collection<? extends T> c) {
        return min(c, null);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static <T> T min(Collection<? extends T> c, Comparator<? super T> cmp) {
        Iterator<? extends T> it = c.iterator();
        T best = it.next();
        while (it.hasNext()) {
            T e = it.next();
            if (Arrays.cmp(e, best, (Comparator) cmp) < 0) best = e;
        }
        return best;
    }

    @SuppressWarnings("unchecked")
    public static <T> Comparator<T> reverseOrder() {
        return (Comparator<T>) new Reverse<Object>(null);
    }

    public static <T> Comparator<T> reverseOrder(Comparator<T> c) {
        return new Reverse<T>(c);
    }

    private static final class Reverse<T> implements Comparator<T> {
        private final Comparator<T> c;

        Reverse(Comparator<T> c) {
            this.c = c;
        }

        @SuppressWarnings("rawtypes")
        public int compare(T a, T b) {
            return Arrays.cmp(b, a, (Comparator) c);
        }
    }

    // ---------------------------------------------------------------- small lists

    public static <T> List<T> singletonList(T o) {
        return nCopies(1, o);
    }

    public static <T> Set<T> singleton(T o) {
        HashSet<T> s = new HashSet<T>(2);
        s.add(o);
        return new UnmodifiableSet<T>(s);
    }

    public static <K, V> Map<K, V> singletonMap(K k, V v) {
        HashMap<K, V> m = new HashMap<K, V>(2);
        m.put(k, v);
        return new UnmodifiableMap<K, V>(m);
    }

    public static <T> List<T> nCopies(final int n, final T o) {
        if (n < 0) throw new IllegalArgumentException("List length = " + n);
        return new Copies<T>(n, o);
    }

    private static final class Copies<T> extends AbstractList<T> implements RandomAccess {
        private final int n;
        private final T o;

        Copies(int n, T o) {
            this.n = n;
            this.o = o;
        }

        public int size() {
            return n;
        }

        public T get(int i) {
            if (i < 0 || i >= n) throw new IndexOutOfBoundsException("Index: " + i + ", Size: " + n);
            return o;
        }
    }

    // ---------------------------------------------------------------- wrappers

    // Hashtable and Vector wrap their views for synchronization; one thread: as is
    static <T> T sync(T c, Object mutex) {
        return c;
    }

    public static <T> List<T> synchronizedList(List<T> l) {
        return l;
    }

    public static <T> Set<T> synchronizedSet(Set<T> s) {
        return s;
    }

    public static <K, V> Map<K, V> synchronizedMap(Map<K, V> m) {
        return m;
    }

    public static <T> Collection<T> synchronizedCollection(Collection<T> c) {
        return c;
    }

    public static <T> List<T> unmodifiableList(List<? extends T> l) {
        return new UnmodifiableList<T>(l);
    }

    public static <T> Set<T> unmodifiableSet(Set<? extends T> s) {
        return new UnmodifiableSet<T>(s);
    }

    public static <K, V> Map<K, V> unmodifiableMap(Map<? extends K, ? extends V> m) {
        return new UnmodifiableMap<K, V>(m);
    }

    public static <T> Collection<T> unmodifiableCollection(Collection<? extends T> c) {
        return new UnmodifiableList<T>(new ArrayList<T>(c));
    }

    private static final class UnmodifiableList<T> extends AbstractList<T> {
        private final List<? extends T> l;

        UnmodifiableList(List<? extends T> l) {
            this.l = l;
        }

        public int size() {
            return l.size();
        }

        public T get(int i) {
            return l.get(i);
        }
    }

    private static final class ReadOnlyIterator<T> implements Iterator<T> {
        private final Iterator<? extends T> it;

        ReadOnlyIterator(Iterator<? extends T> it) {
            this.it = it;
        }

        public boolean hasNext() {
            return it.hasNext();
        }

        public T next() {
            return it.next();
        }

        public void remove() {
            throw new UnsupportedOperationException();
        }
    }

    private static final class UnmodifiableSet<T> extends AbstractSet<T> {
        private final Set<? extends T> s;

        UnmodifiableSet(Set<? extends T> s) {
            this.s = s;
        }

        public int size() {
            return s.size();
        }

        public boolean contains(Object o) {
            return s.contains(o);
        }

        public Iterator<T> iterator() {
            return new ReadOnlyIterator<T>(s.iterator());
        }
    }

    private static final class UnmodifiableMap<K, V> extends AbstractMap<K, V> {
        private final Map<? extends K, ? extends V> m;

        UnmodifiableMap(Map<? extends K, ? extends V> m) {
            this.m = m;
        }

        public int size() {
            return m.size();
        }

        public boolean containsKey(Object k) {
            return m.containsKey(k);
        }

        public V get(Object k) {
            return m.get(k);
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        public Set<Map.Entry<K, V>> entrySet() {
            return new UnmodifiableSet<Map.Entry<K, V>>((Set) m.entrySet());
        }
    }
}
