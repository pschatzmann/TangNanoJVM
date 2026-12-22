// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package java.lang;

/** Runtime-library version. */
public class Error extends Throwable {
    public Error() {}

    public Error(String s) {
        super(s);
    }

    public Error(String s, Throwable cause) {
        super(s, cause);
    }

    public Error(Throwable cause) {
        super(cause);
    }
}
