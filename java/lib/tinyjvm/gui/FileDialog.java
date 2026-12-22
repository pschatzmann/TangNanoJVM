// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// From TinyJVM (lib/java/tinyjvm/gui).
package tinyjvm.gui;

import java.io.File;
import java.util.Arrays;
import java.util.Comparator;

// A dialog to choose a file: the entries of a directory (the directories first), which scroll by dragging.
// A tap on a directory opens it, a tap on a file selects it; Up goes to the parent directory (not above the
// root, see setRoot()), Open passes the selected file to the listener and Cancel closes the dialog.
// The files are read through java.io.File, so the sketch installs a FileSystem (TinyJVM::setFileSystem).
public class FileDialog extends Container {
    private static final int SURFACE = 0xF3EDF7;
    private static final int ON_SURFACE = 0x1D1B20;
    private static final int VARIANT = 0x49454F;
    private static final int LIST_TOP = 62;
    private static final int BUTTONS = 52;   // the height of the button row at the bottom

    // Receives the result of the dialog.
    public interface Listener {
        // A file was chosen: its path.
        void selected(String path);

        // The dialog was closed without a file.
        void cancelled();
    }

    private final String title;
    private final FileList list;
    private Listener listener;
    private String directory = "/";
    private String root;

    public FileDialog(int x, int y, int width, int height, String title) {
        super(x, y, width, height);
        this.title = title;
        this.visible = false;
        list = new FileList(this, 0, LIST_TOP, width, height - LIST_TOP - BUTTONS);
        add(list);
        int by = height - BUTTONS + 8;
        int bw = (width - 32) / 3;
        Button up = new Button("Up", 8, by, bw, 36);
        up.setOnClick(new Runnable() {
            public void run() {
                up();
            }
        });
        add(up);
        Button cancel = new Button("Cancel", 16 + bw, by, bw, 36);
        cancel.setOnClick(new Runnable() {
            public void run() {
                hide();
                if (listener != null) listener.cancelled();
            }
        });
        add(cancel);
        Button open = new Button("Open", 24 + 2 * bw, by, bw, 36);
        open.setOnClick(new Runnable() {
            public void run() {
                String path = list.selectedPath();
                if (path == null) return;
                hide();
                if (listener != null) listener.selected(path);
            }
        });
        add(open);
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    // Up does not go above this directory (null: up to the top of the file system).
    public void setRoot(String root) {
        this.root = root;
    }

    // Shows the dialog on `directory`.
    public void open(String directory) {
        show(directory);
        visible = true;
    }

    public void hide() {
        visible = false;
    }

    // The directory that is shown.
    public String directory() {
        return directory;
    }

    void show(String dir) {
        directory = dir;
        list.load(dir);
    }

    void enter(String name) {
        show(directory.endsWith("/") ? directory + name : directory + "/" + name);
    }

    void up() {
        if (root != null && directory.equals(root)) return;
        String parent = new File(directory).getParent();
        if (parent != null) show(parent);
    }

    @Override
    protected void paint(int ox, int oy) {
        absX = ox + x;
        absY = oy + y;
        Canvas.fillRect(absX, absY, width, height, SURFACE);
        Canvas.text(Canvas.TITLE, title, absX + 16, absY + 8, ON_SURFACE);
        Canvas.text(Canvas.BODY, shorten(directory, width - 32), absX + 16, absY + 38, VARIANT);
        Canvas.fillRect(absX, absY + LIST_TOP - 1, width, 1, 0xCAC4D0);
        Canvas.fillRect(absX, absY + height - BUTTONS, width, 1, 0xCAC4D0);
        super.paint(ox, oy);
    }

    // `text` cut at the front so that it fits `max` pixels.
    static String shorten(String text, int max) {
        if (Canvas.textWidth(Canvas.BODY, text) <= max) return text;
        int start = 0;
        while (start < text.length() - 1 && Canvas.textWidth(Canvas.BODY, "..." + text.substring(start)) > max) {
            start++;
        }
        return "..." + text.substring(start);
    }

    // The scrolling list of the entries of the directory.
    static final class FileList extends Widget {
        private static final int ROW = 30;
        private static final int SELECTED = 0xE8DEF8;

        private final FileDialog owner;
        private String[] names = new String[0];
        private boolean[] dirs = new boolean[0];
        private long[] sizes = new long[0];
        private String error;
        private int scroll;
        private int selected = -1;
        private int startY;
        private int startScroll;
        private boolean moved;

        FileList(FileDialog owner, int x, int y, int width, int height) {
            super(x, y, width, height);
            this.owner = owner;
        }

        void load(String dir) {
            scroll = 0;
            selected = -1;
            File d = new File(dir);
            String[] found = d.list();
            if (found == null) {
                names = new String[0];
                dirs = new boolean[0];
                sizes = new long[0];
                error = "Cannot read this directory";
                return;
            }
            error = found.length == 0 ? "Empty directory" : null;
            final File[] files = new File[found.length];
            for (int i = 0; i < found.length; i++) files[i] = new File(d, found[i]);
            final boolean[] isDir = new boolean[found.length];
            Integer[] order = new Integer[found.length];
            for (int i = 0; i < found.length; i++) {
                isDir[i] = files[i].isDirectory();
                order[i] = Integer.valueOf(i);
            }
            final String[] all = found;
            Arrays.sort(order, new Comparator<Integer>() {
                public int compare(Integer a, Integer b) {
                    if (isDir[a.intValue()] != isDir[b.intValue()]) return isDir[a.intValue()] ? -1 : 1;
                    return all[a.intValue()].compareToIgnoreCase(all[b.intValue()]);
                }
            });
            names = new String[found.length];
            dirs = new boolean[found.length];
            sizes = new long[found.length];
            for (int i = 0; i < found.length; i++) {
                int k = order[i].intValue();
                names[i] = all[k];
                dirs[i] = isDir[k];
                sizes[i] = isDir[k] ? 0 : files[k].length();
            }
        }

        String selectedPath() {
            if (selected < 0) return null;
            String dir = owner.directory();
            return dir.endsWith("/") ? dir + names[selected] : dir + "/" + names[selected];
        }

        private int maxScroll() {
            return Math.max(0, names.length * ROW - height);
        }

        @Override
        protected void paint(int ox, int oy) {
            absX = ox + x;
            absY = oy + y;
            if (error != null) {
                Canvas.text(Canvas.BODY, error, absX + 16, absY + 12, VARIANT);
                return;
            }
            Canvas.clip(absX, absY, width, height);
            int first = scroll / ROW;
            for (int i = first; i < names.length; i++) {
                int ry = absY + i * ROW - scroll;
                if (ry >= absY + height) break;
                if (i == selected) Canvas.fillRect(absX, ry, width, ROW, SELECTED);
                int ty = ry + (ROW - Canvas.textHeight(Canvas.BODY)) / 2;
                String size = dirs[i] ? "" : formatSize(sizes[i]);
                int sizeWidth = size.isEmpty() ? 0 : Canvas.textWidth(Canvas.BODY, size) + 8;
                String name = dirs[i] ? names[i] + "/" : names[i];
                Canvas.text(Canvas.BODY, cut(name, width - 32 - sizeWidth), absX + 16, ty, ON_SURFACE);
                if (!size.isEmpty()) {
                    Canvas.text(Canvas.BODY, size, absX + width - 12 - Canvas.textWidth(Canvas.BODY, size), ty, VARIANT);
                }
            }
            // The position in the list, when it scrolls.
            int max = maxScroll();
            if (max > 0) {
                int bar = Math.max(16, height * height / (names.length * ROW));
                int by = absY + (height - bar) * scroll / max;
                Canvas.fillRect(absX + width - 4, by, 3, bar, 0x79747E);
            }
            Canvas.unclip();
        }

        @Override
        protected void press(int px, int py) {
            startY = py;
            startScroll = scroll;
            moved = false;
        }

        @Override
        protected void drag(int px, int py) {
            int dy = py - startY;
            if (Math.abs(dy) > 6) moved = true;
            if (moved) scroll = Math.max(0, Math.min(maxScroll(), startScroll - dy));
        }

        @Override
        protected void release(int px, int py) {
            if (moved || !containsLastPaint(px, py)) return;
            int index = (py - absY + scroll) / ROW;
            if (index < 0 || index >= names.length) return;
            if (dirs[index]) {
                owner.enter(names[index]);
            } else {
                selected = index;
            }
        }

        // `text` cut at the end so that it fits `max` pixels.
        private static String cut(String text, int max) {
            if (Canvas.textWidth(Canvas.BODY, text) <= max) return text;
            int end = text.length();
            while (end > 1 && Canvas.textWidth(Canvas.BODY, text.substring(0, end) + "...") > max) end--;
            return text.substring(0, end) + "...";
        }

        private static String formatSize(long bytes) {
            if (bytes < 1024) return bytes + " B";
            if (bytes < 1024 * 1024) return (bytes / 1024) + " KB";
            if (bytes < 1024L * 1024 * 1024) return (bytes / (1024 * 1024)) + " MB";
            return (bytes / (1024L * 1024 * 1024)) + " GB";
        }
    }
}
