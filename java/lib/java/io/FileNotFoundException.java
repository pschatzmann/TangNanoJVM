// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package java.io;

/** Runtime-library version. */
public class FileNotFoundException extends IOException {
    public FileNotFoundException() {}

    public FileNotFoundException(String s) {
        super(s);
    }
}
