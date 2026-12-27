package gg.gore.client.performance.p05;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.ToIntFunction;

/** Render-owned sorted view. Verify identity, source order and score on every read.
 * Source order matters because vanilla's sort is stable even on comparator ties.
 */
public final class StableScoreOrder<K, V> {
    private static final int MAX = 256;
    private final ArrayList<V> source = new ArrayList<>();
    private final ArrayList<V> scratch = new ArrayList<>();
    private final int[] points = new int[MAX];
    private final int[] scratchPoints = new int[MAX];
    private K key;
    private List<V> sorted;

    /** Returns null for over-capacity inputs, requiring the original method. */
    public List<V> get(K objective, Map<?, ? extends Map<K, V>> rows,
            ToIntFunction<V> score, Comparator<V> comparator) {
        scratch.clear();
        boolean unchanged = sorted != null && key == objective;
        for (Map<K,V> row : rows.values()) {
            V value = row.get(objective);
            if (value == null) continue;
            int i = scratch.size();
            if (i == MAX) {
                clear();
                return null;
            }
            int p = score.applyAsInt(value);
            if (unchanged && (i >= source.size() || source.get(i) != value || points[i] != p)) unchanged = false;
            scratch.add(value);
            scratchPoints[i] = p;
        }
        if (unchanged && scratch.size() == source.size()) {
            scratch.clear();
            return sorted;
        }
        source.clear();
        source.addAll(scratch);
        System.arraycopy(scratchPoints, 0, points, 0, scratch.size());
        scratch.sort(comparator);
        sorted = Collections.unmodifiableList(new ArrayList<>(scratch));
        scratch.clear();
        key = objective;
        return sorted;
    }

    public void clear() {
        source.clear();
        scratch.clear();
        sorted = null;
        key = null;
    }
}
