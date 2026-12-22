// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Phil Schatzmann
// From TinyJVM (lib/java/tinyjvm/gui).
package tinyjvm.gui;

// The base of the text inputs. A touch on an input gives it the focus and shows the keyboard; the keys
// typed (on the on-screen keyboard or on the desktop keyboard) go to the focused input.
public abstract class TextInput extends Widget {
    public interface Listener {
        void changed(String text);
    }

    private static final int FOCUS_COLOR = 0x6750A4;
    private static final int OUTLINE = 0x79747E;
    private static final int ON_SURFACE = 0x1D1B20;
    private static final int VARIANT = 0x49454F;
    private static final int BLINK_MILLIS = 500;

    private static TextInput focused;
    private static Keyboard keyboard;

    protected String text = "";
    protected String placeholder = "";
    protected final boolean multiline;
    private Listener listener;
    private Runnable onSubmit;

    protected TextInput(int x, int y, int width, int height, boolean multiline) {
        super(x, y, width, height);
        this.multiline = multiline;
    }

    // The keyboard that the inputs show when they get the focus (added to the screen by the program).
    public static void useKeyboard(Keyboard kb) {
        keyboard = kb;
    }

    public String getText() {
        return text;
    }

    public void setText(String text) {
        this.text = text == null ? "" : text;
    }

    public void setPlaceholder(String placeholder) {
        this.placeholder = placeholder;
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    public void setOnSubmit(Runnable handler) {
        onSubmit = handler;
    }

    protected boolean focusedHere() {
        return focused == this;
    }

    @Override
    protected void press(int px, int py) {
        focus();
    }

    // Gives this input the focus and shows the keyboard (as a tap does).
    public void focus() {
        focused = this;
        if (keyboard != null) keyboard.setVisible(true);
    }

    // Gives the focus away and hides the keyboard.
    static void unfocus() {
        focused = null;
        if (keyboard != null) keyboard.setVisible(false);
    }

    // Delivers a key to the focused input.
    static void typed(int key) {
        if (focused == null) return;
        focused.type(key);
    }

    private void type(int key) {
        if (key == 8) {
            if (text.length() > 0) text = text.substring(0, text.length() - 1);
        } else if (key == 10) {
            if (multiline) {
                text = text + "\n";
            } else if (onSubmit != null) {
                onSubmit.run();
            }
        } else if (key >= 32 && key < 127) {
            text = text + (char) key;
        } else {
            return;
        }
        if (listener != null) listener.changed(text);
    }

    // The box, the text (or the placeholder), and a blinking cursor while focused.
    protected void paintBox(int ox, int oy, int radius) {
        absX = ox + x;
        absY = oy + y;
        boolean focus = focusedHere();
        Canvas.fillRoundRect(absX, absY, width, height, radius, focus ? FOCUS_COLOR : OUTLINE);
        Canvas.fillRoundRect(absX + 2, absY + 2, width - 4, height - 4, Math.max(0, radius - 2), 0xFEF7FF);
        int lineH = Canvas.textHeight(Canvas.BODY) + 2;
        int tx = absX + 12;
        int ty = absY + (multiline ? 8 : (height - lineH) / 2);
        if (text.length() == 0) {
            Canvas.text(Canvas.BODY, placeholder, tx, ty, VARIANT);
        } else {
            int line = 0;
            int start = 0;
            for (int i = 0; i <= text.length(); i++) {
                if (i == text.length() || text.charAt(i) == '\n') {
                    Canvas.text(Canvas.BODY, text.substring(start, i), tx, ty + line * lineH, ON_SURFACE);
                    start = i + 1;
                    line++;
                }
            }
            if (focus && (System.currentTimeMillis() / BLINK_MILLIS) % 2 == 0) {
                int lastStart = text.lastIndexOf('\n') + 1;
                int cursorLine = line - 1;
                int cursorX = tx + Canvas.textWidth(Canvas.BODY, text.substring(lastStart));
                Canvas.fillRect(cursorX, ty + cursorLine * lineH, 2, lineH - 2, ON_SURFACE);
            }
        }
    }
}
