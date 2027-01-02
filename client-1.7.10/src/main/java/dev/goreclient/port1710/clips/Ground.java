package dev.goreclient.port1710.clips;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Everything that has to be known before a clip can start: the map, who is where, the player list, the scoreboard.
 * It keeps the packets that made it so, and lets go of each one that a later packet has made pointless.
 * So hours on a server stay about as large as the place you are in.
 */
final class Ground {
    private static final class Item {
        final long order; final Rec rec;
        Item(long order, Rec rec) { this.order = order; this.rec = rec; }
    }
    private static final class Column {
        final List<Item> parts = new ArrayList<>();
        final Map<Long, Item> blocks = new HashMap<>();
    }
    private static final class Body {
        Item spawn;
        String player;   // its line in the player list, which servers often take away again right after
        final List<Item> line = new ArrayList<>();
        final List<Item> moves = new ArrayList<>(), others = new ArrayList<>();
        final Map<Object, Item> latest = new HashMap<>();
    }

    private final boolean modern;   // 1.8.9, otherwise 1.7.10
    private final Map<Long, Column> columns = new HashMap<>();
    private final Map<Integer, Body> bodies = new HashMap<>();
    private final Map<String, List<Item>> lists = new HashMap<>();   // players, goals and teams
    private final Map<String, Item> single = new HashMap<>();
    private final Map<String, Item> world = new HashMap<>();   // the border and the last explosions
    private int booms;
    private int self = Integer.MIN_VALUE, dimension = Integer.MIN_VALUE;
    private long order;

    Ground(boolean modern) { this.modern = modern; }

    Ground copy() {
        Ground to = new Ground(modern);
        for (Map.Entry<Long, Column> e : columns.entrySet()) {
            Column c = new Column();
            c.parts.addAll(e.getValue().parts);
            c.blocks.putAll(e.getValue().blocks);
            to.columns.put(e.getKey(), c);
        }
        for (Map.Entry<Integer, Body> e : bodies.entrySet()) {
            Body b = new Body(), from = e.getValue();
            b.spawn = from.spawn; b.player = from.player; b.line.addAll(from.line);
            b.moves.addAll(from.moves); b.others.addAll(from.others); b.latest.putAll(from.latest);
            to.bodies.put(e.getKey(), b);
        }
        for (Map.Entry<String, List<Item>> e : lists.entrySet()) to.lists.put(e.getKey(), new ArrayList<>(e.getValue()));
        to.single.putAll(single);
        to.world.putAll(world);
        to.booms = booms;
        to.self = self; to.dimension = dimension; to.order = order;
        return to;
    }

    boolean started() { return single.containsKey("login"); }

    /** All that is still needed, in the order it came. */
    List<Rec> records() {
        Map<Item, Boolean> seen = new IdentityHashMap<>();
        for (Column c : columns.values()) { all(seen, c.parts); all(seen, c.blocks.values()); }
        for (Body b : bodies.values()) {
            if (b.spawn != null) seen.put(b.spawn, true);
            all(seen, b.line); all(seen, b.moves); all(seen, b.others); all(seen, b.latest.values());
        }
        for (List<Item> l : lists.values()) all(seen, l);
        all(seen, single.values());
        all(seen, world.values());
        List<Item> items = new ArrayList<>(seen.keySet());
        Collections.sort(items, (a, b) -> Long.compare(a.order, b.order));
        List<Rec> out = new ArrayList<>(items.size());
        for (Item i : items) out.add(i.rec);
        return out;
    }
    private static void all(Map<Item, Boolean> seen, Iterable<Item> items) { for (Item i : items) seen.put(i, true); }

    void add(Rec rec) {
        Item item = new Item(order++, rec);
        switch (rec.type) {
            case Rec.SELF: single.put("self", item); return;
            case Rec.SLOT: single.put("slot" + rec.data()[0], item); return;
            case Rec.HUD: single.put("hud" + new Rec.In(rec.data()).text(), item); return;
            case Rec.OTHER: {
                Body body = bodies.get(new Rec.In(rec.data()).i32());
                if (body != null) body.latest.put(-1, item);
                return;
            }
            case Rec.PACKET: break;
            default: return;
        }
        try { packet(item, new Rec.In(rec.data())); }
        catch (IndexOutOfBoundsException odd) { /* not a packet this version knows */ }
    }

    private int who(Rec.In in) { return modern ? in.var() : in.i32(); }

    private void packet(Item item, Rec.In in) {
        int id = in.var();
        switch (id) {
            case 0x01:   // joined, or a proxy moved us on
                self = in.i32();
                in.u8();
                dimension = (byte) in.u8();
                emptyWorld();
                Map<String, List<Item>> players = new HashMap<>();
                for (Map.Entry<String, List<Item>> e : lists.entrySet()) if (e.getKey().startsWith("p:")) players.put(e.getKey(), e.getValue());
                lists.clear(); lists.putAll(players);
                single.keySet().removeIf(key -> !key.startsWith("slot") && !key.startsWith("hud") && !key.equals("self") && !key.equals("tab"));
                single.put("login", item);
                return;
            case 0x07: {
                int next = in.i32();
                if (next != dimension) { emptyWorld(); dimension = next; }
                bodies.remove(self);
                single.put("respawn", item);
                return;
            }
            case 0x03: single.put("time", item); return;
            case 0x05: single.put("spawn", item); return;
            case 0x06: single.put("health", item); return;
            case 0x08: single.put("place", item); return;
            case 0x09: single.put("held", item); return;
            case 0x1F: single.put("xp", item); return;
            case 0x39: single.put("able", item); return;
            case 0x41: single.put("hard", item); return;
            case 0x43: single.put("camera", item); return;
            case 0x47: single.put("tab", item); return;
            case 0x2B: single.put("game" + in.u8(), item); return;
            case 0x44: world.put("border" + in.var(), item); return;
            case 0x27: world.put("boom" + booms++ % 200, item); return;
            case 0x34: single.put("map" + in.var() + map(in), item); return;

            case 0x21: {
                long key = column(in.i32(), in.i32());
                boolean whole = in.u8() != 0;
                int parts = in.i16();
                if (!whole) { at(key).parts.add(item); return; }
                Column old = columns.remove(key);
                if (parts != 0) at(key).parts.add(item);
                else if (old != null && !old.parts.isEmpty()) at(key).parts.add(item);   // it may have come in a parcel that is still needed
                return;
            }
            case 0x26: {
                List<Long> keys = new ArrayList<>();
                if (modern) {
                    in.u8();
                    for (int n = in.var(); n > 0; n--) { keys.add(column(in.i32(), in.i32())); in.i16(); }
                } else {
                    int n = in.i16(), size = in.i32();
                    in.at += 1 + size;
                    for (; n > 0; n--) { keys.add(column(in.i32(), in.i32())); in.i32(); }
                }
                for (long key : keys) { columns.remove(key); at(key).parts.add(item); }
                return;
            }
            case 0x22: {
                // Kept as long as one of its blocks is the last word about that spot.
                Map<Long, Item> blocks = at(column(in.i32(), in.i32())).blocks;
                int n = modern ? in.var() : in.i16();
                if (!modern) in.i32();
                for (; n > 0; n--) {
                    int p = in.i16();
                    if (modern) in.var(); else in.i16();
                    blocks.put(spot(p >> 12, p & 255, p >> 8, 0), item);
                }
                return;
            }
            case 0x23: case 0x33: case 0x35: {
                int x, y, z;
                if (modern) { long p = in.i64(); x = (int) (p >> 38); y = (int) (p << 26 >> 52); z = (int) (p << 38 >> 38); }
                else { x = in.i32(); y = id == 0x23 ? in.u8() : in.i16(); z = in.i32(); }
                at(column(x >> 4, z >> 4)).blocks.put(spot(x, y, z, id == 0x23 ? 0 : id == 0x33 ? 1 : 2), item);
                return;
            }

            case 0x0C: case 0x0E: case 0x0F: case 0x10: case 0x11: {
                Body body = new Body();
                body.spawn = item;
                bodies.put(in.var(), body);
                if (id == 0x0C && modern) {
                    body.player = person(in);
                    List<Item> line = lists.get(body.player);
                    if (line != null) body.line.addAll(line);
                }
                return;
            }
            case 0x13:
                for (int n = modern ? in.var() : in.u8(); n > 0; n--) bodies.remove(who(in));
                return;
            case 0x18: {
                Body body = body(who(in));
                if (body == null) return;
                body.moves.clear();
                body.moves.add(item);
                return;
            }
            case 0x15: case 0x16: case 0x17: {
                int who = who(in);
                Body body = body(who);
                if (body != null) body.moves.add(item);
                return;
            }
            case 0x04: {
                Body body = body(who(in));
                if (body != null) body.latest.put(0x400 + in.i16(), item);
                return;
            }
            case 0x19: case 0x12: {
                Body body = body(who(in));
                if (body != null) body.latest.put(id, item);
                return;
            }
            case 0x1B: {
                Body body = body(in.i32());
                if (body != null) body.latest.put(id, item);
                return;
            }
            case 0x1D: case 0x1E: {   // an effect comes or goes
                Body body = body(who(in));
                if (body != null) body.latest.put("effect" + in.u8(), item);
                return;
            }
            case 0x1C: case 0x20: {
                Body body = body(who(in));
                if (body == null) return;
                String what = id == 0x1C ? watched(in) : traits(in);
                // One that speaks about the same things takes the place of the one before.
                if (what == null) body.others.add(item); else body.latest.put(what, item);
                return;
            }

            case 0x38: players(item, in); return;
            case 0x3B: {
                String key = "o:" + in.text();
                if (!modern) in.text();
                named(key, in.u8(), item);
                return;
            }
            case 0x3C: {
                String who = in.text();
                int action = in.u8();
                if (action == 1 && !modern) { String start = "score:" + who + "\0"; single.keySet().removeIf(k -> k.startsWith(start)); return; }
                String goal = in.text(), key = "score:" + who + "\0" + goal;
                if (action == 1 && goal.isEmpty()) single.keySet().removeIf(k -> k.startsWith(key));
                else if (action == 1) single.remove(key);
                else single.put(key, item);
                return;
            }
            case 0x3D: single.put("shown" + in.u8(), item); return;
            case 0x3E: named("t:" + in.text(), in.u8(), item); return;
            default:   // sounds, particles, chat, windows: over the moment they happened
        }
    }

    /** Goals and teams: 0 makes one, 1 removes it, 2 changes how it looks, the rest add or drop members. */
    private void named(String key, int mode, Item item) {
        if (mode == 1) {
            lists.remove(key);
            single.remove("look" + key);
            if (key.startsWith("o:")) { String end = "\0" + key.substring(2); single.keySet().removeIf(k -> k.startsWith("score:") && k.endsWith(end)); }
            return;
        }
        List<Item> list = lists.get(key);
        if (mode == 0 || list == null) lists.put(key, list = new ArrayList<>());
        if (mode == 2) single.put("look" + key, item); else list.add(item);
    }

    private void players(Item item, Rec.In in) {
        if (!modern) {
            String key = "p:" + in.text();
            if (in.u8() != 0) lists.put(key, new ArrayList<>(Collections.singletonList(item))); else lists.remove(key);
            return;
        }
        int action = in.var();
        for (int n = in.var(); n > 0; n--) {
            String key = person(in);
            if (action == 4) {
                lists.remove(key); single.remove("ping" + key); single.remove("mode" + key); single.remove("name" + key);
                for (Body body : bodies.values()) if (key.equals(body.player)) body.line.add(item);
                continue;
            }
            if (action == 2) { in.var(); single.put("ping" + key, item); continue; }
            if (action == 0) lists.remove(key);
            if (action == 1) { in.var(); single.put("mode" + key, item); continue; }
            if (action == 3) { if (in.u8() != 0) in.text(); single.put("name" + key, item); continue; }
            lists.computeIfAbsent(key, k -> new ArrayList<>()).add(item);
            if (action == 0) {
                in.text();
                for (int k = in.var(); k > 0; k--) { in.text(); in.text(); if (in.u8() != 0) in.text(); }
                in.var(); in.var();
                if (in.u8() != 0) in.text();
            }
        }
    }

    private static long spot(int x, int y, int z, int kind) { return (long) (x & 15) << 20 | (long) (z & 15) << 16 | (y & 0xfff) << 4 | kind; }

    /** Which part of a map was drawn. */
    private String map(Rec.In in) {
        if (!modern) {
            in.i16();
            int kind = in.u8();
            return kind == 0 ? " " + in.u8() + " " + in.u8() : "k" + kind;
        }
        in.u8();
        for (int n = in.var(); n > 0; n--) { in.u8(); in.u8(); in.u8(); }
        int wide = in.u8();
        return wide == 0 ? "k" : " " + wide + " " + in.u8() + " " + in.u8() + " " + in.u8();
    }

    /** Which values a packet about a body sets, or null if that is hard to say. */
    private static String watched(Rec.In in) {
        StringBuilder out = new StringBuilder("sees");
        for (int b; (b = in.u8()) != 127;) {
            out.append(' ').append(b);
            switch (b >> 5) {
                case 0: in.u8(); break;
                case 1: in.i16(); break;
                case 2: case 3: in.i32(); break;
                case 4: in.text(); break;
                case 6: case 7: in.i32(); in.i32(); in.i32(); break;
                default: return null;
            }
        }
        return out.toString();
    }
    private String traits(Rec.In in) {
        StringBuilder out = new StringBuilder("is");
        for (int n = in.i32(); n > 0; n--) {
            out.append(' ').append(in.text());
            in.f64();
            for (int k = modern ? in.var() : in.i16(); k > 0; k--) { in.i64(); in.i64(); in.f64(); in.u8(); }
        }
        return out.toString();
    }

    private static String person(Rec.In in) { return "p:" + Long.toHexString(in.i64()) + "-" + Long.toHexString(in.i64()); }
    private void emptyWorld() { columns.clear(); bodies.clear(); world.clear(); }
    private static long column(int x, int z) { return (long) x << 32 | z & 0xffffffffL; }
    private Column at(long key) { return columns.computeIfAbsent(key, k -> new Column()); }
    private Body body(int id) { return id == self ? bodies.computeIfAbsent(id, k -> new Body()) : bodies.get(id); }
}
