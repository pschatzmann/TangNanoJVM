// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// From TinyJVM (lib/java/tinyjvm/gui).
package tinyjvm.gui;

import java.util.ArrayList;

// The on-screen keyboard. It is shown while a text input has the focus; a key tap is typed into that input.
// The keyboard is a child of the screen, added last.
//
// Three layouts: the letters (with shift: the next letter is a capital), the digits with the common symbols
// (?123), and the other symbols (#+=). Together they have every printable ASCII character. ABC goes back to the
// letters. Each layout has backspace, space and enter.
public class Keyboard extends Widget {
    private static final int LETTERS = 0;
    private static final int NUMBERS = 1;
    private static final int SYMBOLS = 2;

    // The character rows of the layouts; the third row is framed by a mode key and backspace.
    private static final String[][] ROWS = {
        {"qwertyuiop", "asdfghjkl", "zxcvbnm"},
        {"1234567890", "@#$%&*-+()", ".,?!'\"/"},
        {"[]{}<>^~`|", "_=\\:;", ".,?!'\"/"},
    };

    // The codes of the keys that do not type a character (enter and backspace type 10 and 8).
    private static final int SHIFT = -2;
    private static final int TO_NUMBERS = -3;
    private static final int TO_SYMBOLS = -4;
    private static final int TO_LETTERS = -5;

    private static final int KEY = 0xE8DEF8;
    private static final int KEY_SPECIAL = 0xCAC4D0;
    private static final int KEY_DOWN = 0xB9A9DB;
    private static final int BACKGROUND = 0xE7E0EC;
    private static final int ON_SURFACE = 0x1D1B20;

    private int layout = LETTERS;
    private boolean shift;
    private int downKey = -1;

    // The keys as they were last laid out: bounds, label and code.
    private final ArrayList<int[]> bounds = new ArrayList<int[]>();
    private final ArrayList<String> labels = new ArrayList<String>();
    private final ArrayList<Integer> codes = new ArrayList<Integer>();

    public Keyboard(int x, int y, int width, int height) {
        super(x, y, width, height);
        this.visible = false;
    }

    @Override
    public void setVisible(boolean visible) {
        if (visible && !this.visible) {
            layout = LETTERS;  // each time it opens, the keyboard starts with the letters
            shift = false;
        }
        super.setVisible(visible);
    }

    // Places the keys of the current layout (absolute coordinates).
    private void layoutKeys() {
        bounds.clear();
        labels.clear();
        codes.clear();
        int kw = (width - 8) / 10;
        int kh = (height - 8) / 4;
        int left = absX + 4;
        String[] rows = ROWS[layout];
        for (int r = 0; r < 2; r++) {
            String row = rows[r];
            int indent = (10 - row.length()) * kw / 2;  // shorter rows are centered
            for (int i = 0; i < row.length(); i++) {
                char c = row.charAt(i);
                if (layout == LETTERS && shift) c = Character.toUpperCase(c);
                key(left + indent + i * kw, r, kw, String.valueOf(c), c);
            }
        }
        // Row 3: a mode key, the characters, backspace.
        int side = (10 * kw - rows[2].length() * kw) / 2;
        if (layout == LETTERS) {
            key(left, 2, side, shift ? "SHIFT" : "shift", SHIFT);
        } else if (layout == NUMBERS) {
            key(left, 2, side, "#+=", TO_SYMBOLS);
        } else {
            key(left, 2, side, "123", TO_NUMBERS);
        }
        String row = rows[2];
        for (int i = 0; i < row.length(); i++) {
            char c = row.charAt(i);
            if (layout == LETTERS && shift) c = Character.toUpperCase(c);
            key(left + side + i * kw, 2, kw, String.valueOf(c), c);
        }
        key(left + side + row.length() * kw, 2, side, "del", 8);
        // Row 4: the layout switch, space, enter.
        if (layout == LETTERS) {
            key(left, 3, 2 * kw, "?123", TO_NUMBERS);
        } else {
            key(left, 3, 2 * kw, "ABC", TO_LETTERS);
        }
        key(left + 2 * kw, 3, 5 * kw, "space", ' ');
        key(left + 7 * kw, 3, 3 * kw, "enter", 10);
    }

    private void key(int kx, int row, int w, String label, int code) {
        int kh = (height - 8) / 4;
        bounds.add(new int[] {kx, absY + 4 + row * kh, w - 3, kh - 3});
        labels.add(label);
        codes.add(Integer.valueOf(code));
    }

    @Override
    protected void paint(int ox, int oy) {
        absX = ox + x;
        absY = oy + y;
        layoutKeys();
        Canvas.fillRect(absX, absY, width, height, BACKGROUND);
        for (int i = 0; i < bounds.size(); i++) {
            int[] b = bounds.get(i);
            int code = codes.get(i).intValue();
            boolean special = code < 0 || code == 8 || code == 10;
            int color = i == downKey ? KEY_DOWN : (code == SHIFT && shift) ? KEY_DOWN : special ? KEY_SPECIAL : KEY;
            Canvas.fillRoundRect(b[0], b[1], b[2], b[3], 6, color);
            String label = labels.get(i);
            int tx = b[0] + (b[2] - Canvas.textWidth(Canvas.BODY, label)) / 2;
            Canvas.text(Canvas.BODY, label, tx, b[1] + (b[3] - Canvas.textHeight(Canvas.BODY)) / 2, ON_SURFACE);
        }
    }

    // The index of the key under a touch point (absolute coordinates), or -1.
    private int keyAt(int px, int py) {
        for (int i = 0; i < bounds.size(); i++) {
            int[] b = bounds.get(i);
            // the gap between the keys counts to the key on its left / above
            if (px >= b[0] && px < b[0] + b[2] + 3 && py >= b[1] && py < b[1] + b[3] + 3) return i;
        }
        return -1;
    }

    @Override
    protected void press(int px, int py) {
        downKey = keyAt(px, py);
        if (downKey < 0) return;
        int code = codes.get(downKey).intValue();
        if (code < 0 && code != SHIFT) downKey = -1;  // a new layout: the index means another key there
        switch (code) {
            case SHIFT:
                shift = !shift;
                break;
            case TO_NUMBERS:
                layout = NUMBERS;
                break;
            case TO_SYMBOLS:
                layout = SYMBOLS;
                break;
            case TO_LETTERS:
                layout = LETTERS;
                break;
            default:
                TextInput.typed(code);
                if (layout == LETTERS && shift && Character.isLetter((char) code)) shift = false;  // one capital
                break;
        }
    }

    @Override
    protected void release(int px, int py) {
        downKey = -1;
    }
}
