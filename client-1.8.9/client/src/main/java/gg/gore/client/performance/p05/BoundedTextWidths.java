package gg.gore.client.performance.p05;

import java.util.LinkedHashMap;
import java.util.function.ToIntFunction;

/** Exact string keys with a renderer identity and full font-mode generation. */
public final class BoundedTextWidths {
    private static final int LIMIT = 256;
    private final LinkedHashMap<String,Integer> widths = new LinkedHashMap<>(32, .75f, true);
    private Object owner;
    private int generation;
    private boolean unicode, bidi;

    public int width(Object font, int epoch, boolean unicode, boolean bidi, String value, ToIntFunction<String> measure) {
        if (font != owner || epoch != generation || unicode != this.unicode || bidi != this.bidi) {
            clear();
            owner = font;
            generation = epoch;
            this.unicode = unicode;
            this.bidi = bidi;
        }
        if (value == null || value.length() > 128) return measure.applyAsInt(value);
        Integer previous = widths.get(value);
        if (previous != null) return previous;
        int result = measure.applyAsInt(value);
        if (widths.size() == LIMIT) widths.remove(widths.keySet().iterator().next());
        widths.put(value, result);
        return result;
    }

    public void clear() {
        widths.clear();
        owner = null;
    }
}
