// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package java.lang;

/** A native method has no implementation. */
public class UnsatisfiedLinkError extends Error {
    public UnsatisfiedLinkError() {}

    public UnsatisfiedLinkError(String s) {
        super(s);
    }
}
