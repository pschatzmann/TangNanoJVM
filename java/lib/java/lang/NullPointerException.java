// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package java.lang;

/** Runtime-library version. */
public class NullPointerException extends RuntimeException {
    public NullPointerException() {}

    public NullPointerException(String s) {
        super(s);
    }
}
