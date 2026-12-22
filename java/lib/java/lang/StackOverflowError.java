// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package java.lang;

/** Runtime-library version: thrown when a thread's stack region is full. */
public class StackOverflowError extends Error {
    public StackOverflowError() {}

    public StackOverflowError(String s) {
        super(s);
    }
}
