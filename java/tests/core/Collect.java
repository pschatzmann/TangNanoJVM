// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// SD_BOOT (the collection classes do not fit in the boot ROM)
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Stack;
import java.util.StringTokenizer;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * java.util collections (from the TinyJVM / Harmony class library), Arrays,
 * Collections, clone. HashMap/HashSet iteration order differs from the JDK,
 * so those are printed sorted.
 */
public class Collect {
    static class Point implements Cloneable, Comparable<Point> {
        int x, y;

        Point(int x, int y) {
            this.x = x;
            this.y = y;
        }

        public Point clone() {
            try {
                return (Point) super.clone();
            } catch (CloneNotSupportedException e) {
                throw new RuntimeException(e);
            }
        }

        public int compareTo(Point o) {
            return x != o.x ? x - o.x : y - o.y;
        }

        public boolean equals(Object o) {
            return o instanceof Point && ((Point) o).x == x && ((Point) o).y == y;
        }

        public int hashCode() {
            return Objects.hash(x, y);
        }

        public String toString() {
            return "(" + x + "," + y + ")";
        }
    }

    static class ByLength implements Comparator<String> {
        public int compare(String a, String b) {
            return a.length() - b.length();
        }
    }

    public static void main(String[] args) {
        List<Integer> list = new ArrayList<Integer>();
        for (int i = 0; i < 12; i++) list.add(i * 7 % 10);
        System.out.println(list + " size " + list.size());
        list.remove(Integer.valueOf(4));
        list.remove(0);
        list.add(2, 99);
        int sum = 0;
        for (int v : list) sum += v;
        System.out.println(list + " sum " + sum + " idx " + list.indexOf(99) + " has 3 " + list.contains(3));
        Collections.sort(list);
        System.out.println(list + " max " + Collections.max(list) + " min " + Collections.min(list));
        Collections.reverse(list);
        System.out.println(list.subList(1, 4) + " " + list.get(0));
        for (Iterator<Integer> it = list.iterator(); it.hasNext(); ) {
            if (it.next() % 2 == 0) it.remove();
        }
        System.out.println("odd " + list);

        LinkedList<String> ll = new LinkedList<String>(Arrays.asList("b", "c"));
        ll.addFirst("a");
        ll.addLast("d");
        System.out.println(ll + " " + ll.getFirst() + ll.getLast() + " " + ll.removeFirst() + ll.pollLast() + " " + ll);

        Map<String, Integer> counts = new HashMap<String, Integer>();
        StringTokenizer st = new StringTokenizer("the quick brown fox jumps over the lazy dog the end", " ");
        while (st.hasMoreTokens()) {
            String w = st.nextToken();
            Integer c = counts.get(w);
            counts.put(w, c == null ? 1 : c + 1);
        }
        System.out.println(counts.size() + " words, the=" + counts.get("the") + " fox=" + counts.get("fox")
                + " cat=" + counts.get("cat") + " " + new TreeMap<String, Integer>(counts));
        Map<String, Integer> lhm = new LinkedHashMap<String, Integer>();
        lhm.put("one", 1);
        lhm.put("two", 2);
        lhm.put("three", 3);
        lhm.remove("two");
        lhm.put("four", 4);
        System.out.println(lhm + " " + lhm.keySet() + " " + lhm.values() + " " + lhm.containsKey("one"));

        HashSet<Point> points = new HashSet<Point>();
        points.add(new Point(1, 2));
        points.add(new Point(3, 4));
        points.add(new Point(1, 2));
        System.out.println(points.size() + " " + points.contains(new Point(3, 4)) + " " + new TreeSet<Point>(points));
        Map<Integer, String> big = new HashMap<Integer, String>();
        for (int i = 0; i < 200; i++) big.put(i, "v" + i);
        for (int i = 0; i < 200; i += 2) big.remove(i);
        System.out.println(big.size() + " " + big.get(101) + " " + big.get(100));

        TreeMap<String, Integer> tm = new TreeMap<String, Integer>();
        String[] names = {"delta", "alpha", "echo", "charlie", "bravo"};
        for (int i = 0; i < names.length; i++) tm.put(names[i], i);
        System.out.println(tm + " first " + tm.firstKey() + " last " + tm.lastKey()
                + " head " + tm.headMap("charlie") + " ceil " + tm.ceilingKey("c"));

        ArrayDeque<Integer> dq = new ArrayDeque<Integer>();
        for (int i = 0; i < 5; i++) {
            dq.addLast(i);
            dq.addFirst(-i);
        }
        System.out.println(dq.size() + " " + dq.peekFirst() + " " + dq.peekLast() + " " + dq.pollFirst() + " " + dq.pollLast());
        Stack<String> stack = new Stack<String>();
        stack.push("x");
        stack.push("y");
        System.out.println(stack.peek() + stack.pop() + stack.pop() + " " + stack.isEmpty());

        int[] arr = {5, 3, 9, 1, 7, 2, 8, 6, 4, 0, 11, 10};
        int[] copy = arr.clone();
        Arrays.sort(arr);
        System.out.println(Arrays.toString(arr) + " " + Arrays.binarySearch(arr, 7) + " " + Arrays.toString(copy));
        String[] words = {"pear", "fig", "banana", "kiwi", "apple"};
        Arrays.sort(words);
        System.out.println(Arrays.toString(words));
        Arrays.sort(words, new ByLength());
        System.out.println(Arrays.asList(words) + " " + Arrays.equals(arr, copy) + " " + Arrays.hashCode(new int[] {1, 2}));
        Arrays.sort(words, Collections.<String>reverseOrder());
        System.out.println(String.join(",", words));

        Point p = new Point(5, 6);
        Point q = p.clone();
        q.x = 50;
        System.out.println(p + " " + q + " " + (p != q));
        @SuppressWarnings("unchecked")
        ArrayList<Integer> al2 = (ArrayList<Integer>) new ArrayList<Integer>(Arrays.asList(1, 2, 3)).clone();
        al2.add(4);
        System.out.println(al2 + " " + Collections.nCopies(3, "ab") + " " + Collections.frequency(al2, 2));

        Random r = new Random(42);
        System.out.println(r.nextInt(100) + " " + r.nextInt(100) + " " + r.nextInt() + " " + r.nextLong() + " " + r.nextBoolean());
        StringBuffer sb = new StringBuffer("abc");
        sb.append(1).append('x').insert(0, "<").reverse();
        System.out.println(sb + " " + Byte.parseByte("-12") + " " + Short.valueOf((short) 300) + " " + Objects.equals(null, null));
        try {
            list.get(100);
        } catch (IndexOutOfBoundsException e) {
            System.out.println("ioobe");
        }
        try {
            new ArrayList<String>().iterator().next();
        } catch (java.util.NoSuchElementException e) {
            System.out.println("nsee");
        }
        try {
            Collections.unmodifiableList(list).add(1);
        } catch (UnsupportedOperationException e) {
            System.out.println("uoe");
        }
    }
}
