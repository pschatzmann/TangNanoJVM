// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// UART_IN: hello\nworld 42\nend\n
import java.io.IOException;

/** System.in from the serial input: reads lines until "end". */
public class SerialEcho {
    static String line() throws IOException {
        StringBuilder sb = new StringBuilder();
        int c;
        while ((c = System.in.read()) != '\n' && c >= 0) sb.append((char) c);
        return sb.toString();
    }

    public static void main(String[] args) throws IOException {
        System.out.println("ready");
        for (;;) {
            String s = line();
            if (s.equals("end")) break;
            System.out.println("got '" + s + "' " + s.length());
        }
        System.out.println("bye");
    }
}
