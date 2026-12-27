package gg.gore.client.performance;

import gg.gore.client.performance.p05.P05StackGuard;
import java.util.List;
import net.minecraft.client.render.TextRenderUtils;
import net.minecraft.client.render.TextRenderer;
import net.minecraft.text.Formatting;
import net.minecraft.text.LiteralText;
import net.minecraft.text.Style;
import net.minecraft.text.Text;

/** Retains only the private, first-line layout consumed by the exact sign renderer. */
public final class SignLineLayout {
    public static final boolean ENABLED = P05StackGuard.requested("p04SignLayout") && SignLayoutGuard.allowed();
    private static final int CAPACITY = 256;
    private static final int MAX_LENGTH = 64;
    private static final String RESET = Formatting.RESET.toString();

    private static final class Entry {
        final String raw, formatted;
        final List<Text> wrapped;
        final Text first;
        Entry(String raw, String formatted, List<Text> wrapped) {
            this.raw = raw; this.formatted = formatted; this.wrapped = wrapped; this.first = wrapped.get(0);
        }
    }

    private final Thread owner = Thread.currentThread();
    private final Entry[] slots = new Entry[CAPACITY];
    private Entry pendingHit;
    private String pendingRaw;
    private List<Text> pendingWrapped;
    private int pendingIndex;

    public List<Text> wrap(Text line, int width, TextRenderer font, boolean trimSpace, boolean keepColors) {
        if (Thread.currentThread() != owner) return TextRenderUtils.wrapText(line, width, font, trimSpace, keepColors);
        clearPending();
        if (width != 90 || trimSpace || !keepColors || line == null || line.getClass() != LiteralText.class
                || font == null || font.getClass() != TextRenderer.class || !line.getSiblings().isEmpty()) {
            return TextRenderUtils.wrapText(line, width, font, trimSpace, keepColors);
        }
        String raw = ((LiteralText) line).getRawString();
        Style style = line.getStyle();
        if (raw == null || raw.length() > MAX_LENGTH || style.getClass() != Style.class || !style.isEmpty()
                || !style.asString().isEmpty() || style.getInsertion() != null) {
            return TextRenderUtils.wrapText(line, width, font, trimSpace, keepColors);
        }
        int hash = raw.hashCode();
        int index = (hash ^ (hash >>> 16)) & (CAPACITY - 1);
        Entry entry = slots[index];
        if (entry != null && raw.equals(entry.raw)) {
            // The retained value is the unwrapped layout only. Recheck the current
            // font's actual width on every hit; pack changes, failed reloads, font
            // replacement and Unicode toggles cannot make a wrapped line stale.
            int currentWidth = font.getWidth(raw);
            if (currentWidth >= 0 && currentWidth <= width) {
                pendingHit = entry;
                return entry.wrapped;
            }
            return TextRenderUtils.wrapText(line, width, font, trimSpace, keepColors);
        }
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c < 32 || c > 126) return TextRenderUtils.wrapText(line, width, font, trimSpace, keepColors);
        }
        List<Text> wrapped = TextRenderUtils.wrapText(line, width, font, trimSpace, keepColors);
        if (wrapped != null && wrapped.size() == 1 && wrapped.get(0) != null) {
            pendingRaw = raw;
            pendingWrapped = wrapped;
            pendingIndex = index;
        }
        return wrapped;
    }

    public String formatted(Text first) {
        if (Thread.currentThread() != owner) return first.getFormattedString();
        Entry hit = pendingHit;
        String raw = pendingRaw;
        List<Text> wrapped = pendingWrapped;
        int index = pendingIndex;
        clearPending();
        if (hit != null && first == hit.first) return hit.formatted;
        String formatted = first.getFormattedString();
        // Publish only the exact vanilla result from the observed consumer. The
        // two resets are the pinned BaseText root and its single literal child.
        // Any additional structure or split line is deliberately not retained.
        if (wrapped != null && first == wrapped.get(0) && raw != null
                && formatted.length() == raw.length() + RESET.length() * 2
                && formatted.startsWith(RESET) && formatted.endsWith(RESET)
                && formatted.regionMatches(RESET.length(), raw, 0, raw.length())) {
            slots[index] = new Entry(raw, formatted, wrapped);
        }
        return formatted;
    }

    private void clearPending() {
        pendingHit = null;
        pendingRaw = null;
        pendingWrapped = null;
    }
}
