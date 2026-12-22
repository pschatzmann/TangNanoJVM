// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package java.lang;

/** Runtime-library version. */
public class UnsupportedOperationException extends RuntimeException {
    public UnsupportedOperationException() {}

    public UnsupportedOperationException(String s) {
        super(s);
    }

    public UnsupportedOperationException(String s, Throwable cause) {
        super(s, cause);
    }

    public UnsupportedOperationException(Throwable cause) {
        super(cause);
    }
}
