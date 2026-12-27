package gg.gore.client.performance.p05;

import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.text.LiteralText;
import net.minecraft.text.Style;
import net.minecraft.text.Text;

/** Only render strings are retained. The mutable Text tree remains the source of truth. */
public final class LiteralRenderTextCache {
    private static final int MAX_ENTRIES = 128, MAX_NODES = 16, MAX_CHARS = 512;
    private final Map<Text, Entry> entries = new IdentityHashMap<>();
    private final String[] content = new String[MAX_NODES], style = new String[MAX_NODES];
    private int count, chars;
    private static final class Entry {
        final String[] content, style;
        final String rendered;
        Entry(String[] c, String[] s, int n, String rendered) {
            content = java.util.Arrays.copyOf(c, n);
            style = java.util.Arrays.copyOf(s, n);
            this.rendered = rendered;
        }
    }
    public String format(Text text) {
        count = chars = 0;
        if (!capture(text, 0)) {
            entries.remove(text);
            return text.getFormattedString();
        }
        Entry prior = entries.get(text);
        if (prior != null && prior.content.length == count) {
            boolean same = true;
            for (int i = 0; i < count; i++) {
                if (!content[i].equals(prior.content[i]) || !style[i].equals(prior.style[i])) {
                    same = false; break;
                }
            }
            if (same) return prior.rendered;
        }
        String result = text.getFormattedString();
        if (entries.size() >= MAX_ENTRIES && prior == null) entries.clear();
        entries.put(text, new Entry(content, style, count, result));
        return result;
    }
    private boolean capture(Text text, int depth) {
        if (depth >= MAX_NODES || count == MAX_NODES || text == null || text.getClass() != LiteralText.class) return false;
        String raw = ((LiteralText)text).getRawString();
        Style actualStyle = text.getStyle();
        if (raw == null || actualStyle.getClass() != Style.class) return false;
        String formatting = actualStyle.asString();
        chars += raw.length() + formatting.length();
        if (chars > MAX_CHARS) return false;
        content[count] = raw;
        style[count++] = formatting;
        for (Text child : text.getSiblings()) if (!capture(child, depth+1)) return false;
        return true;
    }
    public void clear() {
        entries.clear();
        java.util.Arrays.fill(content, null);
        java.util.Arrays.fill(style, null);
    }
}
