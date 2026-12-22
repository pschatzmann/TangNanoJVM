// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// SD_DATA
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;

/** FAT32 writing: create, append, overwrite, multi-cluster files, delete. */
public class FileWrite {
    static String readAll(String name) throws IOException {
        InputStream in = new FileInputStream(name);
        StringBuilder sb = new StringBuilder();
        int c;
        while ((c = in.read()) >= 0) sb.append((char) c);
        in.close();
        return sb.toString();
    }

    public static void main(String[] args) throws IOException {
        PrintStream p = new PrintStream(new FileOutputStream("DATA/OUT.TXT"));
        p.println("first line");
        p.printf("%d squared is %d%n", 12, 144);
        p.close();
        System.out.print(readAll("DATA/OUT.TXT"));
        FileOutputStream a = new FileOutputStream("DATA/OUT.TXT", true);
        a.write("appended\n".getBytes());
        a.close();
        System.out.print(readAll("DATA/OUT.TXT"));
        System.out.println(new File("DATA/OUT.TXT").length());

        // 3000 bytes: several sectors (and clusters on the 512 B-cluster card)
        FileOutputStream big = new FileOutputStream(new File("DATA", "BIG2.BIN"));
        byte[] chunk = new byte[100];
        for (int k = 0; k < 30; k++) {
            for (int i = 0; i < 100; i++) chunk[i] = (byte) (k * 100 + i);
            big.write(chunk);
        }
        big.close();
        InputStream in = new FileInputStream("DATA/BIG2.BIN");
        byte[] all = new byte[4000];
        int n = 0, r;
        while ((r = in.read(all, n, all.length - n)) > 0) n += r;
        in.close();
        boolean ok = n == 3000;
        for (int i = 0; i < n; i++) ok &= all[i] == (byte) i;
        System.out.println("big " + n + " " + ok);

        // overwrite with less: truncates
        FileOutputStream o = new FileOutputStream("DATA/BIG2.BIN");
        o.write('x');
        o.close();
        System.out.println(new File("DATA/BIG2.BIN").length() + " " + readAll("DATA/BIG2.BIN"));

        System.out.println(new File("DATA/OUT.TXT").delete() + " " + new File("DATA/OUT.TXT").exists()
                + " " + new File("DATA/NONE.TXT").delete());
        System.out.println(new File("DATA/BIG2.BIN").delete() + " " + readAll("DATA/HELLO.TXT").length());
        try {
            new FileOutputStream("NODIR/X.TXT");
        } catch (IOException e) {
            System.out.println("no dir");
        }
    }
}
