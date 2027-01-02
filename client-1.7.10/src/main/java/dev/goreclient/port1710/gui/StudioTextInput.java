package dev.goreclient.port1710.gui;

import gg.gore.menu.Iron;
import org.lwjgl.input.Keyboard;

import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;

/** A line to type in, cut into the iron. In design pixels, see {@link Iron}. Letters are only measured while drawing, the mouse uses what was drawn. */
final class StudioTextInput {
    static final float SIZE = 21;
    /** Pressing Enter, and every change of the text. */
    Runnable enter, changed;
    private float x, y, width = 1, height = 1, pad = 16;
    private float[] edge = {0};
    private String measured = "";
    private float unit;
    private int maxLength = 32, caret, anchor, first, ticks;
    private String value = "", placeholder = "";
    private boolean focused;

    StudioTextInput(int maxLength, String placeholder) { this.maxLength = maxLength; this.placeholder = placeholder; }

    String getText() { return value; }
    void setText(String text) {
        value = clean(text, maxLength);
        caret = anchor = value.length(); first = 0; ticks = 0;
    }
    void setPlaceholder(String placeholder) { this.placeholder = placeholder; }
    String placeholder() { return placeholder; }
    boolean isFocused() { return focused; }
    void setFocused(boolean focused) { if (this.focused != focused) ticks = 0; this.focused = focused; }
    void selectAll() { anchor = 0; caret = value.length(); }
    void tick() { ticks = (ticks + 1) % 20; }

    private float space() { return Math.max(0, width - 2 * pad); }
    private int previous(int i) { return i == 0 ? 0 : value.offsetByCodePoints(i, -1); }
    private int next(int i) { return i == value.length() ? i : value.offsetByCodePoints(i, 1); }
    private float between(int a, int b) { return edge[b] - edge[a]; }
    private int end() {
        int end = first;
        while (end < value.length() && between(first, next(end)) <= space()) end = next(end);
        return end;
    }
    private void measure(float u) {
        if (measured.equals(value) && unit == u && edge.length == value.length() + 1) return;
        edge = new float[value.length() + 1];
        for (int i = 0; i < value.length();) {
            int n = next(i);
            float w = Iron.width(value.substring(0, n), SIZE, Iron.BOLD);
            for (int k = i + 1; k <= n; k++) edge[k] = w;
            i = n;
        }
        measured = value; unit = u;
    }
    private void adjustView() {
        first = Math.min(first, Math.min(caret, value.length()));
        while (first < caret && between(first, caret) > space()) first = next(first);
        while (first > 0 && between(previous(first), value.length()) <= space()) first = previous(first);
    }
    private int position(float mouseX) {
        if (!measured.equals(value)) return caret;
        float p = mouseX - x - pad;
        int last = end();
        for (int i = first; i < last; i = next(i)) if (p < (between(first, i) + between(first, next(i))) / 2) return i;
        return last;
    }
    /** Only the words. The screen draws the slot under them. u: real pixels in one design pixel. */
    void render(float x, float y, float width, float height, float pad, float u) {
        this.x = x; this.y = y; this.width = width; this.height = height; this.pad = pad;
        measure(u);
        adjustView();
        int end = end();
        float left = x + pad, middle = y + height / 2;
        int a = Math.max(first, Math.min(caret, anchor)), b = Math.min(end, Math.max(caret, anchor));
        if (focused && a < b) Iron.fill(left + between(first, a), y + 10, between(a, b), height - 20, Iron.SELECT);
        if (value.isEmpty()) Iron.text(Iron.fit(placeholder, space(), SIZE, Iron.BOLD), left, middle, SIZE, Iron.BOLD, focused ? Iron.tint(Iron.CAP, .6f) : Iron.CAP);
        else Iron.text(value.substring(first, end), left, middle, SIZE, Iron.BOLD, Iron.INK);
        if (focused && ticks < 10 && caret >= first && caret <= end)
            Iron.fill(left + between(first, caret), y + 11, Math.max(2, 1.01f / u), height - 22, Iron.LIT);
    }

    void press(float mx) { move(position(mx), shift()); }
    void drag(float mx) {
        if (!focused) return;
        if (mx < x + pad) move(previous(caret), true);
        else if (mx >= x + width - pad) move(next(caret), true);
        else move(position(mx), true);
    }
    private static boolean shift() { return Keyboard.isKeyDown(Keyboard.KEY_LSHIFT) || Keyboard.isKeyDown(Keyboard.KEY_RSHIFT); }
    private static boolean ctrl() { return Keyboard.isKeyDown(Keyboard.KEY_LCONTROL) || Keyboard.isKeyDown(Keyboard.KEY_RCONTROL); }
    private void move(int index, boolean select) { caret = index; if (!select) anchor = caret; ticks = 0; }
    private int word(int start, boolean forward) {
        int i = start;
        if (forward) {
            while (i < value.length() && !Character.isWhitespace(value.codePointAt(i))) i = next(i);
            while (i < value.length() && Character.isWhitespace(value.codePointAt(i))) i = next(i);
        } else {
            while (i > 0 && Character.isWhitespace(value.codePointBefore(i))) i = previous(i);
            while (i > 0 && !Character.isWhitespace(value.codePointBefore(i))) i = previous(i);
        }
        return i;
    }
    private static String clean(String text, int limit) {
        if (text == null) return "";
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < text.length();) {
            int cp = text.codePointAt(i); i += Character.charCount(cp);
            if (Character.isISOControl(cp) || cp == '\u00a7' || (cp >= 0xd800 && cp <= 0xdfff)) continue;
            if (out.length() + Character.charCount(cp) > limit) break;
            out.appendCodePoint(cp);
        }
        return out.toString();
    }
    private void replace(String text) {
        int a = Math.min(caret, anchor), b = Math.max(caret, anchor);
        String insert = clean(text, Math.max(0, maxLength - value.length() + b - a));
        value = value.substring(0, a) + insert + value.substring(b);
        move(a + insert.length(), false); first = Math.min(first, a);
    }
    private boolean copy() {
        if (caret == anchor) return true;
        try {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(value.substring(Math.min(caret, anchor), Math.max(caret, anchor))), null);
            return true;
        } catch (RuntimeException unavailable) { return false; }
    }
    private void paste() {
        try {
            Object text = Toolkit.getDefaultToolkit().getSystemClipboard().getData(DataFlavor.stringFlavor);
            if (text instanceof String) replace((String) text);
        } catch (Exception unavailable) { /* Clipboard may be busy; keep current value. */ }
    }
    boolean keyPressed(char chr, int key) {
        if (!focused) return false;
        if (key == Keyboard.KEY_RETURN || key == Keyboard.KEY_NUMPADENTER) {
            if (enter == null) return false;
            enter.run(); return true;
        }
        String before = value;
        boolean used = edit(chr, key);
        if (changed != null && !before.equals(value)) changed.run();
        return used;
    }
    private boolean edit(char chr, int key) {
        boolean select = shift(), control = ctrl();
        if (control) {
            switch (key) {
                case Keyboard.KEY_A: selectAll(); ticks = 0; return true;
                case Keyboard.KEY_C: copy(); return true;
                case Keyboard.KEY_X: if (copy()) replace(""); return true;
                case Keyboard.KEY_V: paste(); return true;
                default: break;
            }
        }
        switch (key) {
            case Keyboard.KEY_HOME: move(0, select); return true;
            case Keyboard.KEY_END: move(value.length(), select); return true;
            case Keyboard.KEY_LEFT: move(!select && caret != anchor ? Math.min(caret, anchor) : control ? word(caret, false) : previous(caret), select); return true;
            case Keyboard.KEY_RIGHT: move(!select && caret != anchor ? Math.max(caret, anchor) : control ? word(caret, true) : next(caret), select); return true;
            case Keyboard.KEY_BACK: if (caret == anchor) anchor = control ? word(caret, false) : previous(caret); replace(""); return true;
            case Keyboard.KEY_DELETE: if (caret == anchor) anchor = control ? word(caret, true) : next(caret); replace(""); return true;
            case Keyboard.KEY_ESCAPE: case Keyboard.KEY_TAB: return false;
            default: if (!control && chr >= 32 && !Character.isISOControl(chr) && chr != '\u00a7' && !Character.isSurrogate(chr)) { replace(String.valueOf(chr)); return true; } return false;
        }
    }
}
