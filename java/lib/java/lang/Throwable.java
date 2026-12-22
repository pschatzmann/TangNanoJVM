// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package java.lang;

import tinyjvm.Rt;

/**
 * Runtime-library version: message and cause, no stack trace.
 * Thrown by athrow; handlers are found by tinyjvm.Rt.athrow.
 */
public class Throwable {
    private String message;
    private Throwable cause;

    public Throwable() {}

    public Throwable(String message) {
        this.message = message;
    }

    public Throwable(String message, Throwable cause) {
        this.message = message;
        this.cause = cause;
    }

    public Throwable(Throwable cause) {
        this.message = cause == null ? null : cause.toString();
        this.cause = cause;
    }

    public String getMessage() {
        return message;
    }

    public String getLocalizedMessage() {
        return getMessage();
    }

    public Throwable getCause() {
        return cause;
    }

    public Throwable initCause(Throwable cause) {
        this.cause = cause;
        return this;
    }

    public void addSuppressed(Throwable t) {}

    public String toString() {
        String m = getLocalizedMessage();
        String n = Rt.className(this);
        return m != null ? n + ": " + m : n;
    }

    /** Prints toString() (there is no stack trace). */
    public void printStackTrace() {
        System.err.println(this);
    }
}
