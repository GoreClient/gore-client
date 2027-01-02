package dev.goreclient.port1710.clips;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/** The last minutes on one server. Only the clip thread touches it. */
final class Tape {
    static final int LONGEST = 20 * 60 * 20;   // 20 minutes, so a forgotten recording cannot fill the memory
    private final boolean modern;
    private final Ground ground;
    private final ArrayDeque<Rec> recent = new ArrayDeque<>();
    private int last;
    private long held;

    Tape(boolean modern) { this.modern = modern; ground = new Ground(modern); }

    /** keep: how many ticks back stay whole. */
    void add(Rec rec, int keep) {
        rec.squeeze();
        recent.add(rec);
        held += rec.held();
        last = Math.max(last, rec.tick);
        // No more than 192 MB of moments, whatever the server sends.
        while (!recent.isEmpty() && (recent.peek().tick < last - keep || held > 192L << 20)) {
            Rec old = recent.poll();
            held -= old.held();
            ground.add(old);
        }
    }

    int first() { return recent.isEmpty() ? last : recent.peek().tick; }
    int last() { return last; }
    long size() { return held; }

    /** A clip from one tick to another. Its own ticks start at 0, and everything from before is in 0. Null when there is nothing to show. */
    List<Rec> cut(int from, int to) {
        Ground start = ground.copy();
        List<Rec> rest = new ArrayList<>();
        for (Iterator<Rec> i = recent.iterator(); i.hasNext();) {
            Rec rec = i.next();
            if (rec.tick <= from) start.add(rec); else if (rec.tick <= to) rest.add(rec);
        }
        if (!start.started()) return null;
        List<Rec> out = new ArrayList<>();
        for (Rec rec : start.records()) out.add(rec.at(0, 0));
        for (Rec rec : rest) out.add(rec.at(rec.tick - from, rec.part));
        return out;
    }
}
