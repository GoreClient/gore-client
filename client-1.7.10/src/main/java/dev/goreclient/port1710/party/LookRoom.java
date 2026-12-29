package dev.goreclient.port1710.party;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.net.URI;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The live list of Gore players on this server. The service sends all of them while the world is still loading and every
 * change after that, so a cape is there the first time its owner comes into view. Players are scrambled codes: only
 * somebody we already see can be matched. Without a connection the slower questions in GoreCloudCosmetics still work.
 */
public final class LookRoom {
    private static final String ADDRESS = System.getProperty("gore.looks.url", "wss://party.goreclient.com/v1/looks");
    private static final boolean OFF = Boolean.getBoolean("gore.looks.forceOff");
    // Somebody whose connection hiccups comes back within seconds. Their cape stays on meanwhile.
    private static final long SECOND = 1_000_000_000L, GRACE = 45 * SECOND, LOST = 240 * SECOND;
    private static final int MOST = 6000;
    private static LookRoom current;

    private static final class Entry {
        final String cape;
        volatile long until;   // 0 while in the room, otherwise when to forget them
        Entry(String cape) { this.cape = cape; }
    }

    private final PartyPass pass;
    private final String scope;
    private final Map<String, Entry> looks = new ConcurrentHashMap<>();
    private volatile String wanted;   // our own cape, null until we are really on the server
    private volatile boolean stopped, live;
    private volatile PartySocket socket;

    private LookRoom(PartyPass pass, String scope) { this.pass = pass; this.scope = scope; }

    /** Once a tick, on the game thread. No scope means no server. No cape means still joining. */
    public static void tick(PartyPass pass, String scope, String cape) {
        LookRoom room = current;
        if (room != null && (pass != room.pass || !room.scope.equals(scope))) { room.stop(); room = current = null; }
        if (OFF || pass == null || scope == null) return;
        if (room == null) {
            room = current = new LookRoom(pass, scope);
            room.wanted = cape;
            thread("Gore looks", room::run);
            return;
        }
        if (cape != null && !cape.equals(room.wanted)) {
            room.wanted = cape;
            LookRoom to = room;
            if (room.live) thread("Gore looks sender", to::announce);
        }
    }

    /** The cape of the player with this code, null when they are not on Gore as far as we know. */
    public static String cape(String tag) {
        LookRoom room = current;
        Entry e = room == null ? null : room.looks.get(tag);
        return e == null || e.until != 0 && System.nanoTime() - e.until >= 0 ? null : e.cape;
    }
    public static boolean any() { LookRoom room = current; return room != null && !room.looks.isEmpty(); }
    public static boolean connected() { LookRoom room = current; return room != null && room.live; }

    private static void thread(String name, Runnable task) {
        Thread t = new Thread(task, name);
        t.setDaemon(true);
        t.start();
    }
    private void stop() {
        stopped = true; live = false;
        thread("Gore looks goodbye", () -> { PartySocket s = socket; if (s != null) s.close(); });
    }

    private synchronized void announce() {
        PartySocket s = socket;
        String cape = wanted;
        if (s == null || cape == null || stopped) return;
        try { s.send("c:" + cape); } catch (IOException failure) { s.abort(); }
    }

    private void run() {
        int failures = 0;
        while (!stopped) {
            long began = System.nanoTime();
            try {
                if (!pass.valid()) return;   // a new pass opens a new room
                session();
            } catch (PartySocket.Refused refused) {
                if (refused.code >= 400 && refused.code < 429) return;
            } catch (PartySocket.Closed closed) {
                if (closed.code == 4004) return;   // the same account is on this server in another game
            } catch (Exception failure) {
                // No addresses, names or exceptions in the log.
            } finally {
                live = false;
                PartySocket s = socket;
                socket = null;
                if (s != null) s.abort();
            }
            long now = System.nanoTime();
            for (Entry e : looks.values()) if (e.until == 0) e.until = later(now + LOST);
            failures = now - began > 60 * SECOND ? 0 : Math.min(failures + 1, 7);
            long pause = (500L << failures) + ThreadLocalRandom.current().nextLong(1000);
            for (long end = System.nanoTime() + pause * 1_000_000L; !stopped && System.nanoTime() - end < 0; ) {
                try { Thread.sleep(200); } catch (InterruptedException stop) { return; }
            }
        }
    }
    private static long later(long time) { return time == 0 ? 1 : time; }

    private void session() throws Exception {
        long stamp = System.currentTimeMillis() / 1000L;
        PartySocket s = new PartySocket(URI.create(ADDRESS), pass.header(), 45_000, "X-Gore-Scope: " + scope + "\r\nX-Gore-Stamp: " + stamp
            + "\r\nX-Gore-Sign: " + pass.signText("gore:looks:v1:" + pass.id + ":" + scope + ":" + stamp) + "\r\n");
        socket = s;
        if (stopped) { s.close(); return; }
        live = true;
        announce();
        long beat = System.nanoTime();
        boolean asked = false;
        while (!stopped) {
            String text = s.read();
            long now = System.nanoTime();
            if (text == null) {
                if (asked) throw new IOException("Silent connection");
                asked = true; beat = now; s.send("k"); continue;
            }
            asked = false;
            // A busy room is never quiet, and the service still wants to hear that we are here.
            if (now - beat > 45 * SECOND) { beat = now; s.send("k"); }
            if (!text.equals("k")) apply(new JsonParser().parse(text).getAsJsonObject(), now);
        }
    }

    private void apply(JsonObject m, long now) {
        if (m.has("all") && m.get("all").getAsInt() == 1)   // a fresh list: whoever is not in it any more leaves after the usual time
            for (Entry e : looks.values()) if (e.until == 0 || e.until - now > GRACE) e.until = later(now + GRACE);
        if (m.has("set")) for (JsonElement row : m.getAsJsonArray("set")) {
            JsonArray pair = row.getAsJsonArray();
            String tag = pair.get(0).getAsString(), cape = pair.get(1).getAsString();
            if (tag.length() != 32 || cape.length() > 20) continue;
            if (looks.size() < MOST || looks.containsKey(tag)) looks.put(tag, new Entry(cape));
        }
        if (m.has("out")) for (JsonElement tag : m.getAsJsonArray("out")) {
            Entry e = looks.get(tag.getAsString());
            if (e != null) e.until = later(now + GRACE);
        }
        looks.values().removeIf(e -> e.until != 0 && now - e.until >= 0);
    }
}
