package gg.gore.client.party;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import gg.gore.client.studio.StudioConfig.Mod;
import gg.gore.client.studio.TntTimer;
import io.netty.buffer.Unpooled;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.network.handler.ClientPlayNetworkHandler;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.packet.c2s.play.CustomPayloadC2SPacket;

/**
 * Teammates the server itself tells us about, through Lunar Client's open server API Apollo (MIT). They can use any client
 * and be any distance away. The same way it can tell how long its TNT burns. We only answer a server that says it speaks
 * Apollo, only while the TNT timer or Team tagger with its "Server team" is on, and under our own name. Everything else
 * Apollo can do is ignored.
 */
public final class ServerTeam {
    static final String CHANNEL = "lunar:apollo", JSON = "apollo:json";
    private static final String TYPE = "type.googleapis.com/", PACKAGE = "lunarclient.apollo.";
    private static final int LARGEST = 256 * 1024, MATES = 100;
    private static final long SECOND = 1_000_000_000L;

    /** Where the server says someone is. Moves smoothly between two messages. */
    static final class Mate {
        final UUID id;
        String name, label;
        int rgb = -1, frame;   // -1: the server chose no color. frame: last frame in which the game had this player itself
        long metres = -1, born, step;
        String world = "";
        double x, y, z, x0, y0, z0;
        Mate(UUID id) { this.id = id; }
        double along(long now) { return step <= 0 ? 1 : Math.max(0, Math.min(1, (now - born) / (double) step)); }
        /** Worlds go by the server's own names. Without them there is nothing to compare. */
        boolean here() { return world.isEmpty() || current.isEmpty() || world.equals(current); }
        private void move(String world, double x, double y, double z, long now) {
            double k = along(now), px = x0 + (this.x - x0) * k, py = y0 + (this.y - y0) * k, pz = z0 + (this.z - z0) * k;
            boolean jump = born == 0 || !world.equals(this.world) || (px - x) * (px - x) + (py - y) * (py - y) + (pz - z) * (pz - z) > 40 * 40;
            step = jump ? 0 : Math.min(now - born, 2 * SECOND);
            x0 = jump ? x : px; y0 = jump ? y : py; z0 = jump ? z : pz;
            this.x = x; this.y = y; this.z = z; this.world = world; born = now;
        }
    }

    static Map<UUID, Mate> mates = new HashMap<>();
    private static String current = "";
    private static boolean binary, json, due, told;
    private static long last;

    private ServerTeam() {}

    static boolean team() { return Mod.TEAM_TAGGER.enabled && Mod.TEAM_TAGGER.get(1) != 0; }
    private static boolean on() { return team() || Mod.TNT_TIMER.enabled; }
    static Mate of(PlayerEntity p) { return mates.isEmpty() ? null : mates.get(p.getUuid()); }

    /** A new connection: nothing one server said carries over to the next. */
    public static void joined() { forget(); binary = json = due = told = false; last = 0; }
    private static void forget() { if (!mates.isEmpty()) mates = new HashMap<>(); current = ""; TntTimer.forget(); }

    /** Every tick. Answers the server once it has named the channel. */
    static void tick(Minecraft game) {
        if (!due && !told) return;
        ClientPlayNetworkHandler net = game.getNetworkHandler();
        if (net == null || game.player == null) return;
        if (!on()) {
            if (told) { send(net, "UNREGISTER", names()); told = false; due = true; }
            forget();
            return;
        }
        long now = System.nanoTime();
        if (!due || last != 0 && now - last < SECOND) return;
        due = false; told = true; last = now;
        send(net, "REGISTER", names());
        String version = System.getProperty("gore.release", "");
        if (!version.matches("[0-9.]{1,12}")) version = "0";
        if (binary) send(net, CHANNEL, hello(MINECRAFT, version));
        else send(net, JSON, helloJson(MINECRAFT, version));
    }
    private static final String MINECRAFT = "v1_8";
    private static byte[] names() { return (JSON + "\0" + CHANNEL).getBytes(StandardCharsets.UTF_8); }
    private static void send(ClientPlayNetworkHandler net, String channel, byte[] data) {
        net.sendPacket(new CustomPayloadC2SPacket(channel, new PacketByteBuf(Unpooled.wrappedBuffer(data))));
    }

    static byte[] hello(String minecraft, String version) {
        byte[] game = field(1, minecraft.getBytes(StandardCharsets.UTF_8));
        byte[] client = join(field(1, "gore".getBytes(StandardCharsets.UTF_8)), field(3, version.getBytes(StandardCharsets.UTF_8)));
        return join(field(1, (TYPE + PACKAGE + "player.v1.PlayerHandshakeMessage").getBytes(StandardCharsets.UTF_8)), field(2, join(field(1, game), field(2, client))));
    }
    private static byte[] helloJson(String minecraft, String version) {
        return ("{\"@type\":\"" + TYPE + PACKAGE + "player.v1.PlayerHandshakeMessage\",\"minecraftVersion\":{\"enum\":\"" + minecraft
            + "\"},\"lunarClientVersion\":{\"gitBranch\":\"gore\",\"semver\":\"" + version + "\"}}").getBytes(StandardCharsets.UTF_8);
    }
    static byte[] field(int number, byte[] value) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(value.length + 6);
        out.write(number << 3 | 2);
        int n = value.length;
        while (n > 127) { out.write(n & 127 | 128); n >>>= 7; }
        out.write(n);
        out.write(value, 0, value.length);
        return out.toByteArray();
    }
    static byte[] join(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] p : parts) out.write(p, 0, p.length);
        return out.toByteArray();
    }

    /** Cheap for the channels that are not ours: those are never copied. */
    public static boolean ours(String channel) {
        return CHANNEL.equals(channel) || JSON.equals(channel) || "REGISTER".equals(channel) || "MC|Brand".equals(channel);
    }
    /** On the game's own thread. A server can send anything, so a message that makes no sense is dropped whole. */
    public static void receive(String channel, byte[] data) { receive(channel, data, on(), System.nanoTime()); }
    static void receive(String channel, byte[] data, boolean on, long now) {
        if (data.length > LARGEST) return;
        try {
            if ("REGISTER".equals(channel)) {
                boolean named = false;
                for (String s : new String(data, StandardCharsets.UTF_8).split("\0")) {
                    if (CHANNEL.equals(s)) named = binary = true;
                    else if (JSON.equals(s)) named = json = true;
                }
                if (named) due = true;
            } else if ("MC|Brand".equals(channel)) forget();   // a proxy moved us to another server
            else if (!on || !told) return;
            else if (CHANNEL.equals(channel)) binary(data, now);
            else if (JSON.equals(channel)) text(new String(data, StandardCharsets.UTF_8), now);
        } catch (RuntimeException broken) { /* dropped */ }
    }
    /** Test only. */
    static void answered() { told = true; }
    static boolean waiting() { return due; }

    private static void put(Map<UUID, Mate> next, UUID id, String name, int rgb, String world, double x, double y, double z, long now) {
        if (!(Math.abs(x) < 4e7 && Math.abs(y) < 1e5 && Math.abs(z) < 4e7) || next.size() >= MATES) return;
        Mate m = mates.get(id);
        if (m == null) m = new Mate(id);
        if (name != null && !name.isEmpty()) { if (!name.equals(m.name)) m.metres = -1; m.name = name; }
        if (rgb != -1) m.rgb = rgb;
        m.move(world, x, y, z, now);
        next.put(id, m);
    }

    // --- protobuf ---

    private static void binary(byte[] data, long now) {
        In any = new In(data, 0, data.length), value = new In(data, 0, 0);
        String type = "";
        while (any.more()) {
            int tag = any.tag();
            if (tag == (1 << 3 | 2)) type = any.string(); else if (tag == (2 << 3 | 2)) value = any.message(); else any.skip(tag);
        }
        type = type.substring(type.lastIndexOf('/') + 1);
        if (type.equals(PACKAGE + "team.v1.ResetTeamMembersMessage")) mates = new HashMap<>();
        else if (type.equals(PACKAGE + "player.v1.UpdatePlayerWorldMessage")) {
            String world = "";
            while (value.more()) { int tag = value.tag(); if (tag == (1 << 3 | 2)) world = value.string(); else value.skip(tag); }
            current = world;
        } else if (type.equals(PACKAGE + "team.v1.UpdateTeamMembersMessage")) {
            Map<UUID, Mate> next = new HashMap<>();
            while (value.more()) { int tag = value.tag(); if (tag == (1 << 3 | 2)) member(value.message(), next, now); else value.skip(tag); }
            mates = next;
        } else if (type.equals(PACKAGE + "tntcountdown.v1.SetTntCountdownMessage")) {
            int id = 0, ticks = 0;
            while (value.more()) {
                int tag = value.tag();
                if (tag == (1 << 3 | 2)) for (In e = value.message(); e.more(); ) { int t = e.tag(); if (t == 1 << 3) id = (int) e.varint(); else e.skip(t); }
                else if (tag == 2 << 3) ticks = (int) value.varint(); else value.skip(tag);
            }
            TntTimer.one(id, ticks);
        } else if (type.equals(PACKAGE + "configurable.v1.OverrideConfigurableSettingsMessage")) {
            while (value.more()) { int tag = value.tag(); if (tag == (1 << 3 | 2)) module(value.message()); else value.skip(tag); }
        } else if (type.equals(PACKAGE + "configurable.v1.ConfigurableSettings")) module(value);
    }
    private static void module(In in) {
        String name = "";
        boolean on = false;
        double fuse = 0;
        while (in.more()) {
            int tag = in.tag();
            if (tag == (2 << 3 | 2)) name = in.string();
            else if (tag == 3 << 3) on = in.varint() != 0;
            else if (tag == (4 << 3 | 2)) {
                String key = "";
                double number = 0;
                for (In p = in.message(); p.more(); ) {
                    int t = p.tag();
                    if (t == (1 << 3 | 2)) key = p.string();
                    else if (t == (2 << 3 | 2)) for (In n = p.message(); n.more(); ) { int k = n.tag(); if (k == (2 << 3 | 1)) number = Double.longBitsToDouble(n.fixed64()); else n.skip(k); }
                    else p.skip(t);
                }
                if (key.equals("tnt-ticks")) fuse = number;
            } else in.skip(tag);
        }
        if (name.equals("tnt_countdown")) TntTimer.all(on, fuse);
    }
    private static void member(In in, Map<UUID, Mate> next, long now) {
        long high = 0, low = 0;
        boolean id = false, place = false;
        String name = null, world = "";
        int rgb = -1;
        double x = 0, y = 0, z = 0;
        while (in.more()) {
            int tag = in.tag();
            if (tag == (1 << 3 | 2)) {
                id = true;
                for (In u = in.message(); u.more(); ) { int t = u.tag(); if (t == (1 << 3 | 1)) high = u.fixed64(); else if (t == (2 << 3 | 1)) low = u.fixed64(); else u.skip(t); }
            } else if (tag == (2 << 3 | 2)) { String s = component(in.message(), 0); if (name == null) name = clean(s); }
            else if (tag == (3 << 3 | 2)) {
                place = true;
                for (In p = in.message(); p.more(); ) {
                    int t = p.tag();
                    if (t == (1 << 3 | 2)) world = p.string();
                    else if (t == (2 << 3 | 1)) x = Double.longBitsToDouble(p.fixed64());
                    else if (t == (3 << 3 | 1)) y = Double.longBitsToDouble(p.fixed64());
                    else if (t == (4 << 3 | 1)) z = Double.longBitsToDouble(p.fixed64());
                    else p.skip(t);
                }
            } else if (tag == (4 << 3 | 2)) {
                rgb = 0;
                for (In c = in.message(); c.more(); ) { int t = c.tag(); if (t == (1 << 3)) rgb = (int) c.varint() & 0xffffff; else c.skip(t); }
            } else if (tag == (5 << 3 | 2)) { String s = styled(in.string()); if (!s.isEmpty()) name = s; }
            else in.skip(tag);
        }
        if (id && place) put(next, new UUID(high, low), name, rgb, world, x, y, z, now);
    }
    private static String component(In in, int depth) {
        if (depth > 8) throw new IllegalArgumentException();
        StringBuilder out = new StringBuilder();
        while (in.more()) {
            int tag = in.tag();
            if (tag == (1 << 3 | 2)) out.append(in.string()); else if (tag == (4 << 3 | 2)) out.append(component(in.message(), depth + 1)); else in.skip(tag);
        }
        return out.toString();
    }
    private static final class In {
        private final byte[] data;
        private int at;
        private final int end;
        In(byte[] data, int at, int end) { this.data = data; this.at = at; this.end = end; }
        boolean more() { return at < end; }
        private int next() { if (at >= end) throw new IllegalArgumentException(); return data[at++] & 255; }
        long varint() {
            long v = 0;
            for (int s = 0; s < 64; s += 7) { int b = next(); v |= (long) (b & 127) << s; if (b < 128) return v; }
            throw new IllegalArgumentException();
        }
        int tag() { return (int) varint(); }
        long fixed64() { long v = 0; for (int s = 0; s < 64; s += 8) v |= (long) next() << s; return v; }
        private int length() { long n = varint(); if (n < 0 || n > end - at) throw new IllegalArgumentException(); return (int) n; }
        String string() { int n = length(); String s = new String(data, at, n, StandardCharsets.UTF_8); at += n; return s; }
        In message() { int n = length(); In in = new In(data, at, at + n); at += n; return in; }
        void skip(int tag) {
            int kind = tag & 7;
            if (kind == 0) { varint(); return; }
            int n = kind == 1 ? 8 : kind == 5 ? 4 : kind == 2 ? length() : -1;
            if (n < 0 || n > end - at) throw new IllegalArgumentException();
            at += n;
        }
    }

    // --- JSON ---

    private static void text(String s, long now) {
        JsonObject o = parse(s).getAsJsonObject();
        String type = string(o, "@type", "@type");
        type = type.substring(type.lastIndexOf('/') + 1);
        if (type.equals(PACKAGE + "team.v1.ResetTeamMembersMessage")) mates = new HashMap<>();
        else if (type.equals(PACKAGE + "player.v1.UpdatePlayerWorldMessage")) current = string(o, "world", "world");
        else if (type.equals(PACKAGE + "team.v1.UpdateTeamMembersMessage")) {
            Map<UUID, Mate> next = new HashMap<>();
            if (o.has("members")) for (JsonElement e : o.getAsJsonArray("members")) {
                JsonObject m = e.getAsJsonObject(), id = child(m, "player_uuid", "playerUuid"), at = child(m, "location", "location"), c = child(m, "marker_color", "markerColor");
                if (id == null || at == null) continue;
                String name = styled(string(m, "adventure_json_player_name", "adventureJsonPlayerName"));
                if (name.isEmpty()) name = clean(component(child(m, "player_display_name", "playerDisplayName"), 0));
                put(next, new UUID(half(id, "high64"), half(id, "low64")), name, c == null ? -1 : c.has("color") ? c.get("color").getAsInt() & 0xffffff : 0,
                    string(at, "world", "world"), number(at, "x"), number(at, "y"), number(at, "z"), now);
            }
            mates = next;
        } else if (type.equals(PACKAGE + "tntcountdown.v1.SetTntCountdownMessage")) {
            JsonObject id = child(o, "entity_id", "entityId");
            if (id != null) TntTimer.one((int) number(id, id.has("entity_id") ? "entity_id" : "entityId"), (int) number(o, o.has("duration_ticks") ? "duration_ticks" : "durationTicks"));
        } else if (type.equals(PACKAGE + "configurable.v1.OverrideConfigurableSettingsMessage")) {
            JsonElement all = o.has("configurable_settings") ? o.get("configurable_settings") : o.get("configurableSettings");
            if (all != null) for (JsonElement e : all.getAsJsonArray()) module(e.getAsJsonObject());
        } else if (type.equals(PACKAGE + "configurable.v1.ConfigurableSettings")) module(o);
    }
    private static void module(JsonObject o) {
        if (!string(o, "apollo_module", "apolloModule").equals("tnt_countdown")) return;
        JsonObject p = child(o, "properties", "properties");
        TntTimer.all(o.has("enable") && o.get("enable").getAsBoolean(), p == null ? 0 : number(p, "tnt-ticks"));
    }
    /** Nested too deeply, JSON would run the parser out of stack. */
    private static JsonElement parse(String s) {
        int depth = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '{' || c == '[') { if (++depth > 64) throw new IllegalArgumentException(); } else if (c == '}' || c == ']') depth--;
        }
        return new JsonParser().parse(s);
    }
    private static JsonObject child(JsonObject o, String a, String b) {
        JsonElement e = o.has(a) ? o.get(a) : o.get(b);
        return e != null && e.isJsonObject() ? e.getAsJsonObject() : null;
    }
    private static String string(JsonObject o, String a, String b) {
        JsonElement e = o.has(a) ? o.get(a) : o.get(b);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : "";
    }
    private static double number(JsonObject o, String key) { return o.has(key) ? o.get(key).getAsDouble() : 0; }
    private static long half(JsonObject o, String key) {
        String s = string(o, key, key);
        return s.isEmpty() ? 0 : s.charAt(0) == '-' ? Long.parseLong(s) : Long.parseUnsignedLong(s);
    }
    private static String component(JsonObject o, int depth) {
        if (o == null || depth > 8) return "";
        StringBuilder out = new StringBuilder(string(o, "content", "content"));
        if (o.has("children")) for (JsonElement e : o.getAsJsonArray("children")) out.append(component(e.getAsJsonObject(), depth + 1));
        return out.toString();
    }

    /** Minecraft's JSON text as plain words. */
    private static String styled(String s) {
        if (s.isEmpty()) return "";
        try {
            StringBuilder out = new StringBuilder();
            plain(parse(s), out);
            return clean(out.toString());
        } catch (RuntimeException notJson) { return clean(s); }
    }
    private static void plain(JsonElement e, StringBuilder out) {
        if (e.isJsonPrimitive()) out.append(e.getAsString());
        else if (e.isJsonArray()) for (JsonElement x : (JsonArray) e) plain(x, out);
        else if (e.isJsonObject()) {
            JsonObject o = e.getAsJsonObject();
            if (o.has("text")) out.append(string(o, "text", "text"));
            if (o.has("extra")) plain(o.get("extra"), out);
        }
    }
    private static String clean(String s) {
        s = s.replaceAll("\u00a7.", "").replaceAll("[\\p{Cntrl}\u00a7]", "").trim();
        return s.length() > 40 ? s.substring(0, 40) : s;
    }
}
