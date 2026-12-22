// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package java.lang;

/** Runtime-library version. */
public class OutOfMemoryError extends Error {
    public OutOfMemoryError() {}

    public OutOfMemoryError(String s) {
        super(s);
    }
}
