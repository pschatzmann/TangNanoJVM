// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package java.lang;

/** Runtime-library version. */
public class RuntimeException extends Exception {
    public RuntimeException() {}

    public RuntimeException(String s) {
        super(s);
    }

    public RuntimeException(String s, Throwable cause) {
        super(s, cause);
    }

    public RuntimeException(Throwable cause) {
        super(cause);
    }
}
