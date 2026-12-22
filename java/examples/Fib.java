// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
public class Fib {
    static int fib(int n) {
        return n < 2 ? n : fib(n - 1) + fib(n - 2);
    }

    public static void main(String[] args) {
        for (int i = 0; i <= 20; i++) {
            System.out.println(fib(i));
        }
    }
}
