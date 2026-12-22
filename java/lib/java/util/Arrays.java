// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package java.util;

/**
 * Compact runtime-library version: int, long, char, byte, boolean and
 * Object variants of the common methods (no float/double, no streams).
 * Sorting is a merge sort for objects (stable, as required) and an
 * insertion/merge sort for primitives. Arrays carry no element class on
 * TangNanoJVM, so copyOf of a reference array returns an Object[].
 */
public final class Arrays {
    private Arrays() {}

    // ---------------------------------------------------------------- asList

    @SafeVarargs
    public static <T> List<T> asList(T... a) {
        return new ArrayView<T>(a);
    }

    private static final class ArrayView<E> extends AbstractList<E> implements RandomAccess {
        private final E[] a;

        ArrayView(E[] a) {
            if (a == null) throw new NullPointerException();
            this.a = a;
        }

        public int size() {
            return a.length;
        }

        public E get(int i) {
            return a[i];
        }

        public E set(int i, E e) {
            E old = a[i];
            a[i] = e;
            return old;
        }

        public Object[] toArray() {
            return copyOf(a, a.length);
        }

        public int indexOf(Object o) {
            for (int i = 0; i < a.length; i++) {
                if (o == null ? a[i] == null : o.equals(a[i])) return i;
            }
            return -1;
        }

        public boolean contains(Object o) {
            return indexOf(o) >= 0;
        }
    }

    // ---------------------------------------------------------------- fill

    public static void fill(int[] a, int v) {
        fill(a, 0, a.length, v);
    }

    public static void fill(int[] a, int from, int to, int v) {
        check(a.length, from, to);
        for (int i = from; i < to; i++) a[i] = v;
    }

    public static void fill(long[] a, long v) {
        for (int i = 0; i < a.length; i++) a[i] = v;
    }

    public static void fill(char[] a, char v) {
        fill(a, 0, a.length, v);
    }

    public static void fill(char[] a, int from, int to, char v) {
        check(a.length, from, to);
        for (int i = from; i < to; i++) a[i] = v;
    }

    public static void fill(byte[] a, byte v) {
        fill(a, 0, a.length, v);
    }

    public static void fill(byte[] a, int from, int to, byte v) {
        check(a.length, from, to);
        for (int i = from; i < to; i++) a[i] = v;
    }

    public static void fill(short[] a, short v) {
        for (int i = 0; i < a.length; i++) a[i] = v;
    }

    public static void fill(boolean[] a, boolean v) {
        for (int i = 0; i < a.length; i++) a[i] = v;
    }

    public static void fill(Object[] a, Object v) {
        fill(a, 0, a.length, v);
    }

    public static void fill(Object[] a, int from, int to, Object v) {
        check(a.length, from, to);
        for (int i = from; i < to; i++) a[i] = v;
    }

    private static void check(int length, int from, int to) {
        if (from > to) throw new IllegalArgumentException("fromIndex(" + from + ") > toIndex(" + to + ")");
        if (from < 0) throw new ArrayIndexOutOfBoundsException(from);
        if (to > length) throw new ArrayIndexOutOfBoundsException(to);
    }

    // ---------------------------------------------------------------- copies

    public static int[] copyOf(int[] a, int n) {
        int[] c = new int[n];
        System.arraycopy(a, 0, c, 0, Math.min(n, a.length));
        return c;
    }

    public static long[] copyOf(long[] a, int n) {
        long[] c = new long[n];
        System.arraycopy(a, 0, c, 0, Math.min(n, a.length));
        return c;
    }

    public static char[] copyOf(char[] a, int n) {
        char[] c = new char[n];
        System.arraycopy(a, 0, c, 0, Math.min(n, a.length));
        return c;
    }

    public static byte[] copyOf(byte[] a, int n) {
        byte[] c = new byte[n];
        System.arraycopy(a, 0, c, 0, Math.min(n, a.length));
        return c;
    }

    public static boolean[] copyOf(boolean[] a, int n) {
        boolean[] c = new boolean[n];
        System.arraycopy(a, 0, c, 0, Math.min(n, a.length));
        return c;
    }

    @SuppressWarnings("unchecked")
    public static <T> T[] copyOf(T[] a, int n) {
        Object[] c = new Object[n];
        System.arraycopy(a, 0, c, 0, Math.min(n, a.length));
        return (T[]) c;
    }

    public static int[] copyOfRange(int[] a, int from, int to) {
        int[] c = new int[range(from, to, a.length)];
        System.arraycopy(a, from, c, 0, Math.min(to, a.length) - from);
        return c;
    }

    public static char[] copyOfRange(char[] a, int from, int to) {
        char[] c = new char[range(from, to, a.length)];
        System.arraycopy(a, from, c, 0, Math.min(to, a.length) - from);
        return c;
    }

    public static byte[] copyOfRange(byte[] a, int from, int to) {
        byte[] c = new byte[range(from, to, a.length)];
        System.arraycopy(a, from, c, 0, Math.min(to, a.length) - from);
        return c;
    }

    @SuppressWarnings("unchecked")
    public static <T> T[] copyOfRange(T[] a, int from, int to) {
        Object[] c = new Object[range(from, to, a.length)];
        System.arraycopy(a, from, c, 0, Math.min(to, a.length) - from);
        return (T[]) c;
    }

    private static int range(int from, int to, int length) {
        if (from > to) throw new IllegalArgumentException(from + " > " + to);
        if (from < 0 || from > length) throw new ArrayIndexOutOfBoundsException(from);
        return to - from;
    }

    // ---------------------------------------------------------------- equals, hashCode, toString

    public static boolean equals(int[] a, int[] b) {
        if (a == b) return true;
        if (a == null || b == null || a.length != b.length) return false;
        for (int i = 0; i < a.length; i++) {
            if (a[i] != b[i]) return false;
        }
        return true;
    }

    public static boolean equals(long[] a, long[] b) {
        if (a == b) return true;
        if (a == null || b == null || a.length != b.length) return false;
        for (int i = 0; i < a.length; i++) {
            if (a[i] != b[i]) return false;
        }
        return true;
    }

    public static boolean equals(char[] a, char[] b) {
        if (a == b) return true;
        if (a == null || b == null || a.length != b.length) return false;
        for (int i = 0; i < a.length; i++) {
            if (a[i] != b[i]) return false;
        }
        return true;
    }

    public static boolean equals(byte[] a, byte[] b) {
        if (a == b) return true;
        if (a == null || b == null || a.length != b.length) return false;
        for (int i = 0; i < a.length; i++) {
            if (a[i] != b[i]) return false;
        }
        return true;
    }

    public static boolean equals(Object[] a, Object[] b) {
        if (a == b) return true;
        if (a == null || b == null || a.length != b.length) return false;
        for (int i = 0; i < a.length; i++) {
            if (!Objects.equals(a[i], b[i])) return false;
        }
        return true;
    }

    public static int hashCode(int[] a) {
        if (a == null) return 0;
        int h = 1;
        for (int i = 0; i < a.length; i++) h = 31 * h + a[i];
        return h;
    }

    public static int hashCode(byte[] a) {
        if (a == null) return 0;
        int h = 1;
        for (int i = 0; i < a.length; i++) h = 31 * h + a[i];
        return h;
    }

    public static int hashCode(char[] a) {
        if (a == null) return 0;
        int h = 1;
        for (int i = 0; i < a.length; i++) h = 31 * h + a[i];
        return h;
    }

    public static int hashCode(Object[] a) {
        if (a == null) return 0;
        int h = 1;
        for (int i = 0; i < a.length; i++) h = 31 * h + (a[i] == null ? 0 : a[i].hashCode());
        return h;
    }

    public static String toString(int[] a) {
        if (a == null) return "null";
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < a.length; i++) sb.append(i == 0 ? "" : ", ").append(a[i]);
        return sb.append(']').toString();
    }

    public static String toString(long[] a) {
        if (a == null) return "null";
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < a.length; i++) sb.append(i == 0 ? "" : ", ").append(a[i]);
        return sb.append(']').toString();
    }

    public static String toString(char[] a) {
        if (a == null) return "null";
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < a.length; i++) sb.append(i == 0 ? "" : ", ").append(a[i]);
        return sb.append(']').toString();
    }

    public static String toString(byte[] a) {
        if (a == null) return "null";
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < a.length; i++) sb.append(i == 0 ? "" : ", ").append(a[i]);
        return sb.append(']').toString();
    }

    public static String toString(boolean[] a) {
        if (a == null) return "null";
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < a.length; i++) sb.append(i == 0 ? "" : ", ").append(a[i]);
        return sb.append(']').toString();
    }

    public static String toString(Object[] a) {
        if (a == null) return "null";
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < a.length; i++) sb.append(i == 0 ? "" : ", ").append(a[i]);
        return sb.append(']').toString();
    }

    // ---------------------------------------------------------------- sorting

    public static void sort(int[] a) {
        sort(a, 0, a.length);
    }

    public static void sort(int[] a, int from, int to) {
        check(a.length, from, to);
        if (to - from < 2) return;
        int[] tmp = new int[to - from];
        msort(a, tmp, from, to);
    }

    private static void msort(int[] a, int[] tmp, int lo, int hi) {
        if (hi - lo <= 8) {                      // insertion sort
            for (int i = lo + 1; i < hi; i++) {
                int v = a[i];
                int j = i - 1;
                while (j >= lo && a[j] > v) {
                    a[j + 1] = a[j];
                    j--;
                }
                a[j + 1] = v;
            }
            return;
        }
        int mid = (lo + hi) >>> 1;
        msort(a, tmp, lo, mid);
        msort(a, tmp, mid, hi);
        if (a[mid - 1] <= a[mid]) return;
        System.arraycopy(a, lo, tmp, 0, mid - lo);
        int i = 0, n = mid - lo, j = mid, k = lo;
        while (i < n && j < hi) a[k++] = tmp[i] <= a[j] ? tmp[i++] : a[j++];
        while (i < n) a[k++] = tmp[i++];
    }

    public static void sort(long[] a) {
        for (int i = 1; i < a.length; i++) {      // insertion sort (long compares are traps)
            long v = a[i];
            int j = i - 1;
            while (j >= 0 && a[j] > v) {
                a[j + 1] = a[j];
                j--;
            }
            a[j + 1] = v;
        }
    }

    public static void sort(char[] a) {
        int[] c = new int[a.length];
        for (int i = 0; i < a.length; i++) c[i] = a[i];
        sort(c);
        for (int i = 0; i < a.length; i++) a[i] = (char) c[i];
    }

    public static void sort(byte[] a) {
        int[] c = new int[a.length];
        for (int i = 0; i < a.length; i++) c[i] = a[i];
        sort(c);
        for (int i = 0; i < a.length; i++) a[i] = (byte) c[i];
    }

    public static void sort(Object[] a) {
        sort(a, 0, a.length, null);
    }

    public static void sort(Object[] a, int from, int to) {
        sort(a, from, to, null);
    }

    public static <T> void sort(T[] a, Comparator<? super T> c) {
        sort(a, 0, a.length, c);
    }

    public static <T> void sort(T[] a, int from, int to, Comparator<? super T> c) {
        check(a.length, from, to);
        if (to - from < 2) return;
        Object[] tmp = new Object[to - from];
        msort(a, tmp, from, to, c);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    static int cmp(Object x, Object y, Comparator c) {
        return c != null ? c.compare(x, y) : ((Comparable) x).compareTo(y);
    }

    @SuppressWarnings("rawtypes")
    private static void msort(Object[] a, Object[] tmp, int lo, int hi, Comparator c) {
        if (hi - lo <= 8) {
            for (int i = lo + 1; i < hi; i++) {
                Object v = a[i];
                int j = i - 1;
                while (j >= lo && cmp(a[j], v, c) > 0) {
                    a[j + 1] = a[j];
                    j--;
                }
                a[j + 1] = v;
            }
            return;
        }
        int mid = (lo + hi) >>> 1;
        msort(a, tmp, lo, mid, c);
        msort(a, tmp, mid, hi, c);
        if (cmp(a[mid - 1], a[mid], c) <= 0) return;
        System.arraycopy(a, lo, tmp, 0, mid - lo);
        int i = 0, n = mid - lo, j = mid, k = lo;
        while (i < n && j < hi) a[k++] = cmp(tmp[i], a[j], c) <= 0 ? tmp[i++] : a[j++];
        while (i < n) a[k++] = tmp[i++];
    }

    // ---------------------------------------------------------------- binary search

    public static int binarySearch(int[] a, int key) {
        return binarySearch(a, 0, a.length, key);
    }

    public static int binarySearch(int[] a, int from, int to, int key) {
        int lo = from, hi = to - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (a[mid] < key) lo = mid + 1;
            else if (a[mid] > key) hi = mid - 1;
            else return mid;
        }
        return -(lo + 1);
    }

    public static int binarySearch(char[] a, char key) {
        int lo = 0, hi = a.length - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (a[mid] < key) lo = mid + 1;
            else if (a[mid] > key) hi = mid - 1;
            else return mid;
        }
        return -(lo + 1);
    }

    public static int binarySearch(Object[] a, Object key) {
        return binarySearch(a, key, null);
    }

    @SuppressWarnings("rawtypes")
    public static <T> int binarySearch(T[] a, T key, Comparator<? super T> c) {
        int lo = 0, hi = a.length - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            int r = cmp(a[mid], key, (Comparator) c);
            if (r < 0) lo = mid + 1;
            else if (r > 0) hi = mid - 1;
            else return mid;
        }
        return -(lo + 1);
    }
}
