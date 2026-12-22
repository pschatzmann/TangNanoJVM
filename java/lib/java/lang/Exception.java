// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package java.lang;

/** Runtime-library version. */
public class Exception extends Throwable {
    public Exception() {}

    public Exception(String s) {
        super(s);
    }

    public Exception(String s, Throwable cause) {
        super(s, cause);
    }

    public Exception(Throwable cause) {
        super(cause);
    }
}
