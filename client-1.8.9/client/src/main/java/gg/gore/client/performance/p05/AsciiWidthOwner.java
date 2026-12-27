package gg.gore.client.performance.p05;

import gg.gore.client.hud.HudTextBatch;
import java.util.IdentityHashMap;
import net.minecraft.client.render.TextRenderer;

/** Per-GUI owner; new ASCII retention is independent of the legacy LRU. */
public final class AsciiWidthOwner {
    public static final boolean ENABLED = P05StackGuard.requested("p05AsciiWidths") && P05StackGuard.allowed();
    private static final IdentityHashMap<TextRenderer,Integer> RELOADING = new IdentityHashMap<>();
    private int[] widths;
    private TextRenderer owner;
    private int generation;
    private boolean unicode, bidi;
    private BoundedTextWidths lru;

    public static boolean reloadPending(TextRenderer font) {
        return ENABLED && !RELOADING.isEmpty() && RELOADING.containsKey(font);
    }

    /** Called around the original init invocation on the client resource/render owner. */
    public static void reload(TextRenderer font, Runnable initialize) {
        if (!ENABLED) { initialize.run(); return; }
        Integer depth = RELOADING.get(font);
        RELOADING.put(font, depth == null ? 1 : depth + 1);
        try {
            HudTextBatch.fontReloaded();
            initialize.run();
        } finally {
            try { HudTextBatch.fontReloaded(); }
            finally {
                int remaining = RELOADING.get(font) - 1;
                if (remaining == 0) RELOADING.remove(font);
                else RELOADING.put(font, remaining);
            }
        }
    }

    public int measure(TextRenderer font, String value, boolean retainStrings) {
        if (font.getClass() != TextRenderer.class || reloadPending(font)) return font.getWidth(value);
        if (!ENABLED && !retainStrings) return font.getWidth(value);
        int epoch = HudTextBatch.fontGeneration();
        boolean u = font.getUnicode(), b = font.isBidirectional();
        if (retainStrings) {
            if (lru == null) lru = new BoundedTextWidths();
            return lru.width(font, epoch, u, b, value,
                    ENABLED ? s -> width(font, epoch, u, b, s) : font::getWidth);
        }
        return width(font, epoch, u, b, value);
    }

    private int width(TextRenderer font, int epoch, boolean u, boolean b, String value) {
        if (value == null) return font.getWidth(value);
        if (owner != font || generation != epoch || unicode != u || bidi != b) {
            if (widths == null) widths = new int[128];
            for (int i = 0; i < widths.length; i++) widths[i] = font.getWidth((char)i);
            owner = font; generation = epoch; unicode = u; bidi = b;
        }
        int result = 0;
        boolean bold = false;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            int w;
            if (c < 128) w = widths[c];
            else if (c == 167) w = -1;
            else return font.getWidth(value);
            if (w < 0 && i < value.length() - 1) {
                c = value.charAt(++i);
                if (c == 'l' || c == 'L') bold = true;
                else if (c == 'r' || c == 'R') bold = false;
                w = 0;
            }
            result += w;
            if (bold && w > 0) result++;
        }
        return result;
    }

    public void clear() {
        owner = null;
        if (lru != null) lru.clear();
    }
}
