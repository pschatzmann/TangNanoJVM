// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package java.lang;

/** Runtime-library version. */
public class IllegalStateException extends RuntimeException {
    public IllegalStateException() {}

    public IllegalStateException(String s) {
        super(s);
    }

    public IllegalStateException(String s, Throwable cause) {
        super(s, cause);
    }

    public IllegalStateException(Throwable cause) {
        super(cause);
    }
}
