package dev.goreclient.port1710.party;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import java.io.IOException;
import java.net.URI;
import java.util.Collection;
import java.util.Collections;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Keeps one connection to the party service on its own threads. The game thread only adds to and empties queues. */
final class PartyLink {
    static final int PROTOCOL = 1;
    private final URI address;
    private final PartyPass pass;
    private final int quiet;
    private final BlockingQueue<String> outbox = new ArrayBlockingQueue<>(64);
    private final ConcurrentLinkedQueue<JsonObject> inbox = new ConcurrentLinkedQueue<>();
    private final AtomicInteger waiting = new AtomicInteger();
    private volatile boolean stopped, ready;
    private volatile String status = "Connecting...";
    private volatile PartySocket socket;
    private volatile Collection<String> blocks = Collections.emptyList();
    private volatile boolean open = true;

    PartyLink(URI address, PartyPass pass, boolean open, Collection<String> blocks) { this(address, pass, open, blocks, 45_000); }
    PartyLink(URI address, PartyPass pass, boolean open, Collection<String> blocks, int quiet) {
        this.address = address; this.pass = pass; this.open = open; this.blocks = blocks; this.quiet = quiet;
    }

    void start() { thread("Gore party network", this::run); }
    private static void thread(String name, Runnable task) {
        Thread t = new Thread(task, name);
        t.setDaemon(true);
        t.start();
    }

    boolean ready() { return ready; }
    boolean stopped() { return stopped; }
    /** Empty while connected, otherwise what the player should know. */
    String status() { return status; }

    JsonObject poll() {
        JsonObject next = inbox.poll();
        if (next != null) waiting.decrementAndGet();
        return next;
    }
    boolean send(JsonObject message) { return ready && outbox.offer(message.toString()); }

    void prefs(boolean open, Collection<String> blocks) {
        this.open = open; this.blocks = blocks;
        JsonObject m = new JsonObject();
        m.addProperty("t", "prefs"); m.addProperty("open", open); m.add("blocks", array(blocks));
        send(m);
    }
    private static JsonArray array(Collection<String> values) {
        JsonArray out = new JsonArray();
        for (String v : values) out.add(new JsonPrimitive(v));
        return out;
    }

    void stop() {
        stopped = true; ready = false;
        // Closing touches the network, so never from the game thread.
        thread("Gore party goodbye", () -> { PartySocket s = socket; if (s != null) s.close(); });
    }

    private void run() {
        int failures = 0;
        while (!stopped) {
            long began = System.nanoTime();
            try {
                if (!pass.valid()) { finish("Checking your Minecraft account again..."); return; }
                session();
            } catch (PartySocket.Refused refused) {
                if (refused.code == 401 || refused.code == 403) { finish("Your account could not be checked. Restart the game."); return; }
                status = refused.code == 503 ? "Parties are switched off right now." : "Party service busy. Trying again.";
            } catch (PartySocket.Closed closed) {
                if (closed.code == 4004) { finish("Your party is open in another game."); return; }
                if (closed.code == 4003) { finish("Update Gore to use parties."); return; }
                if (closed.code == 4001) { finish("Your account could not be checked. Restart the game."); return; }
                status = "Connection lost. Trying again.";
            } catch (Exception failure) {
                // No addresses, names or exceptions in the log.
                status = "Party service not reachable. Trying again.";
            } finally {
                ready = false;
                PartySocket s = socket;
                socket = null;
                if (s != null) s.abort();
                outbox.clear();
            }
            failures = System.nanoTime() - began > 60_000_000_000L ? 0 : Math.min(failures + 1, 6);
            long pause = Math.min(60_000, 1000L << failures) + ThreadLocalRandom.current().nextLong(1500);
            for (long end = System.nanoTime() + pause * 1_000_000L; !stopped && System.nanoTime() - end < 0; ) {
                try { Thread.sleep(250); } catch (InterruptedException stop) { return; }
            }
        }
    }
    private void finish(String why) { status = why; stopped = true; }

    private void session() throws Exception {
        PartySocket s = new PartySocket(address, pass.header(), quiet);
        socket = s;
        if (stopped) return;
        boolean asked = false;
        while (!stopped) {
            String text = s.read();
            if (text == null) {
                if (asked) throw new IOException("Silent connection");
                s.send("k"); asked = true; continue;
            }
            asked = false;
            if (text.equals("k")) continue;
            JsonObject m = new JsonParser().parse(text).getAsJsonObject();
            String type = m.get("t").getAsString();
            if (type.equals("hello")) {
                if (m.get("v").getAsInt() != PROTOCOL) throw new PartySocket.Closed(4003);
                String nonce = m.get("nonce").getAsString();
                if (!nonce.matches("[0-9a-f]{64}")) throw new IOException("Bad greeting");
                JsonObject auth = new JsonObject();
                auth.addProperty("t", "auth"); auth.addProperty("v", PROTOCOL); auth.addProperty("sig", pass.sign(nonce));
                auth.addProperty("open", open); auth.add("blocks", array(blocks));
                s.send(auth.toString());
                continue;
            }
            if (type.equals("ready")) {
                ready = true; status = "";
                thread("Gore party sender", () -> pump(s));
            }
            if (waiting.incrementAndGet() > 512) { waiting.decrementAndGet(); continue; }
            inbox.add(m);
        }
    }

    private void pump(PartySocket s) {
        try {
            while (!stopped && socket == s) {
                String text = outbox.poll(1, TimeUnit.SECONDS);
                if (text != null) s.send(text);
            }
        } catch (IOException | InterruptedException failure) { s.abort(); }
    }
}
