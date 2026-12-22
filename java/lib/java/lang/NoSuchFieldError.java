// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package java.lang;

/** Thrown for a missing field; javac's enum-switch tables catch it. */
public class NoSuchFieldError extends Error {
    public NoSuchFieldError() {}

    public NoSuchFieldError(String s) {
        super(s);
    }
}
