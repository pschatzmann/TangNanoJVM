// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package java.lang;

/** Runtime-library version. */
public class IllegalArgumentException extends RuntimeException {
    public IllegalArgumentException() {}

    public IllegalArgumentException(String s) {
        super(s);
    }

    public IllegalArgumentException(String s, Throwable cause) {
        super(s, cause);
    }

    public IllegalArgumentException(Throwable cause) {
        super(cause);
    }
}
