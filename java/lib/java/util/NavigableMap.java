package java.util;

// A sorted map with navigation: the entries closest to a key. The navigation
// methods are defaults built on SortedMap (headMap, tailMap and the first and last
// keys), so any SortedMap that implements those operations can be navigable.
// The range views that return a map (descendingMap, subMap, headMap and tailMap with
// an inclusive flag) are copies: changes to them do not reach this map.
/**
 * A sorted map with methods that find the closest entries to a given key.
 */
public interface NavigableMap<K, V> extends SortedMap<K, V> {

    default Map.Entry<K, V> lowerEntry(K key) {
        return entryOf(lowerKey(key));
    }

    default K lowerKey(K key) {
        SortedMap<K, V> head = headMap(key);
        return head.isEmpty() ? null : head.lastKey();
    }

    default Map.Entry<K, V> floorEntry(K key) {
        return entryOf(floorKey(key));
    }

    default K floorKey(K key) {
        return containsKey(key) ? key : lowerKey(key);
    }

    default Map.Entry<K, V> ceilingEntry(K key) {
        return entryOf(ceilingKey(key));
    }

    default K ceilingKey(K key) {
        if (containsKey(key)) return key;
        SortedMap<K, V> tail = tailMap(key);
        return tail.isEmpty() ? null : tail.firstKey();
    }

    default Map.Entry<K, V> higherEntry(K key) {
        return entryOf(higherKey(key));
    }

    default K higherKey(K key) {
        Comparator<? super K> c = comparator();
        for (K k : tailMap(key).keySet()) {
            int diff = c == null ? ((Comparable<Object>) k).compareTo(key) : c.compare(k, key);
            if (diff > 0) return k;
        }
        return null;
    }

    default Map.Entry<K, V> firstEntry() {
        return isEmpty() ? null : entryOf(firstKey());
    }

    default Map.Entry<K, V> lastEntry() {
        return isEmpty() ? null : entryOf(lastKey());
    }

    default Map.Entry<K, V> pollFirstEntry() {
        Map.Entry<K, V> e = firstEntry();
        if (e != null) remove(e.getKey());
        return e;
    }

    default Map.Entry<K, V> pollLastEntry() {
        Map.Entry<K, V> e = lastEntry();
        if (e != null) remove(e.getKey());
        return e;
    }

    // A copy of this map in reverse key order.
    default NavigableMap<K, V> descendingMap() {
        TreeMap<K, V> reversed = new TreeMap<K, V>(Collections.reverseOrder(comparator()));
        reversed.putAll(this);
        return reversed;
    }

    default NavigableSet<K> navigableKeySet() {
        TreeSet<K> keys = new TreeSet<K>(comparator());
        keys.addAll(keySet());
        return keys;
    }

    default NavigableSet<K> descendingKeySet() {
        return descendingMap().navigableKeySet();
    }

    default NavigableMap<K, V> subMap(K fromKey, boolean fromInclusive, K toKey, boolean toInclusive) {
        Comparator<? super K> c = comparator();
        TreeMap<K, V> out = new TreeMap<K, V>(c);
        for (K k : tailMap(fromKey).keySet()) {
            int low = compare(c, k, fromKey);
            if (low == 0 && !fromInclusive) continue;
            int high = compare(c, k, toKey);
            if (high > 0 || (high == 0 && !toInclusive)) break;
            out.put(k, get(k));
        }
        return out;
    }

    default NavigableMap<K, V> headMap(K toKey, boolean inclusive) {
        Comparator<? super K> c = comparator();
        TreeMap<K, V> out = new TreeMap<K, V>(c);
        for (K k : keySet()) {
            int high = compare(c, k, toKey);
            if (high > 0 || (high == 0 && !inclusive)) break;
            out.put(k, get(k));
        }
        return out;
    }

    default NavigableMap<K, V> tailMap(K fromKey, boolean inclusive) {
        Comparator<? super K> c = comparator();
        TreeMap<K, V> out = new TreeMap<K, V>(c);
        for (K k : tailMap(fromKey).keySet()) {
            if (compare(c, k, fromKey) == 0 && !inclusive) continue;
            out.put(k, get(k));
        }
        return out;
    }

    // Compares two keys with the comparator of the map, or their natural order.
    static <T> int compare(Comparator<? super T> c, T a, T b) {
        return c == null ? ((Comparable<Object>) a).compareTo(b) : c.compare(a, b);
    }

    // An immutable snapshot of the entry for a key, or null.
    default Map.Entry<K, V> entryOf(K key) {
        if (key == null && !containsKey(null)) return null;
        return new AbstractMap.SimpleImmutableEntry<K, V>(key, get(key));
    }
}
