// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
import java.util.Comparator;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.IntBinaryOperator;
import java.util.function.IntFunction;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;

/** Lambdas and method references (desugared by tools/lambdas.py). */
public class Lambdas {
    interface Calc {
        long run(int a, long b);
    }

    private int base = 100;

    private int addBase(int x) {
        return base + x;
    }

    static String twice(String s) {
        return s + s;
    }

    Function<Integer, Integer> adder() {
        return x -> x + base;                        // captures this
    }

    static <T> void sort(T[] a, Comparator<? super T> c) {
        for (int i = 1; i < a.length; i++) {
            for (int j = i; j > 0 && c.compare(a[j - 1], a[j]) > 0; j--) {
                T t = a[j];
                a[j] = a[j - 1];
                a[j - 1] = t;
            }
        }
    }

    static String join(String[] a) {
        StringBuilder sb = new StringBuilder();
        for (String s : a) sb.append(sb.length() > 0 ? "," : "").append(s);
        return sb.toString();
    }

    public static void main(String[] args) {
        Runnable r = () -> System.out.println("run");
        r.run();
        int k = 5;
        IntBinaryOperator op = (a, b) -> a * b + k;     // captures k
        System.out.println(op.applyAsInt(6, 7));
        Function<String, String> f = Lambdas::twice;
        System.out.println(f.apply("ab") + " " + f.andThen(String::length).apply("xyz"));
        Lambdas me = new Lambdas();
        System.out.println(me.adder().apply(5));
        Function<Integer, Integer> g = me::addBase;     // private instance method
        System.out.println(g.apply(1));
        Supplier<StringBuilder> mk = StringBuilder::new;
        StringBuilder sb = mk.get().append("pear");
        String[] l = {"pear", "fig", "apple"};
        sort(l, Comparator.comparing(String::length));
        System.out.println(join(l));
        sort(l, (a, b) -> b.compareTo(a));
        System.out.println(join(l) + " " + sb);
        Predicate<String> p = s -> s.startsWith("p");
        System.out.println(p.test("pear") + " " + p.negate().test("pear"));
        ToIntFunction<String> len = String::length;
        BiFunction<Integer, Integer, Integer> add = Integer::sum;
        System.out.println(len.applyAsInt("hello") + " " + add.apply(2, 3));
        IntFunction<int[]> arr = int[]::new;
        System.out.println(arr.apply(4).length);
        Calc c = (a, b) -> a + b * 2;
        System.out.println(c.run(1, 10000000000L));
        String[] w = {"b", "c", "a"};
        sort(w, Comparator.reverseOrder());
        System.out.println(join(w));
        char ch = 'q';
        Supplier<Character> sc = () -> ch;
        System.out.println(sc.get());
    }
}
