// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package java.lang;

/** Runtime-library version. */
public class NegativeArraySizeException extends RuntimeException {
    public NegativeArraySizeException() {}

    public NegativeArraySizeException(String s) {
        super(s);
    }
}
