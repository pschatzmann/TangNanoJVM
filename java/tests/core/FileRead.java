// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// SD_DATA: the card holds DATA/HELLO.TXT and DATA/BIG.BIN (tools/core_test.py)
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;

/** java.io.File and FileInputStream on the SD card. */
public class FileRead {
    public static void main(String[] args) throws IOException {
        File hello = new File("DATA/HELLO.TXT");
        System.out.println(hello.getName() + " " + hello.exists() + " " + hello.isFile() + " " + hello.length());
        File dir = new File("DATA");
        System.out.println("dir " + dir.isDirectory() + " " + new File("DATA", "NONE.TXT").exists());
        FileInputStream in = new FileInputStream(hello);
        byte[] b = new byte[100];
        int n = in.read(b, 0, b.length);
        System.out.print(new String(b, 0, n));
        System.out.println("then " + in.read());
        in.close();

        // 5000 bytes over 10 clusters: byte by byte, then in blocks after a skip
        in = new FileInputStream("DATA/BIG.BIN");
        int sum = 0, c, count = 0;
        while ((c = in.read()) >= 0) {
            sum = sum * 31 + c;
            count++;
        }
        in.close();
        System.out.println("big " + count + " " + sum);
        in = new FileInputStream(new File(dir, "BIG.BIN"));
        System.out.println("skip " + in.skip(1000) + " available " + in.available());
        byte[] blk = new byte[777];
        sum = 0;
        count = 0;
        while ((n = in.read(blk)) > 0) {
            for (int i = 0; i < n; i++) sum = sum * 31 + (blk[i] & 255);
            count += n;
        }
        System.out.println("blocks " + count + " " + sum);
        try {
            new FileInputStream("DATA/MISSING.TXT");
        } catch (FileNotFoundException e) {
            System.out.println("missing: " + e.getClass().getName());
        }
    }
}
