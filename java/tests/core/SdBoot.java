// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// SD_BOOT
import java.util.ArrayList;

/**
 * Runs from the simulated SD card: java/boot/Boot.java (in the ROM) mounts
 * it, reads BOOT.CFG and loads this class, its nested class and the
 * java.util classes it uses from /CLASSES.PAK on first use.
 */
public class SdBoot {
    static int counter = 5;                 // statics of an SD class: cleared, then <clinit>

    static class Item {
        final String name;

        Item(String name) {
            this.name = name;
        }

        public String toString() {
            return "<" + name + ">";
        }
    }

    public static void main(String[] args) {
        System.out.println("hello from the SD card " + counter);
        ArrayList<Item> list = new ArrayList<Item>();
        list.add(new Item("a"));
        list.add(new Item("b"));
        list.add(0, new Item("c"));
        System.out.println(list + " " + list.size() + " " + list.get(1));
    }
}
