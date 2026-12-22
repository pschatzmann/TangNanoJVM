// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
package java.io;

/** Runtime-library version. */
public interface Closeable extends AutoCloseable {
    void close() throws IOException;
}
