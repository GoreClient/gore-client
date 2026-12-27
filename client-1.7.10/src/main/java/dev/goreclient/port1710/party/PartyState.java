package dev.goreclient.port1710.party;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** What the service told us. Game thread only, no game classes, so it can be tested by itself. */
final class PartyState {
    static final String[] KINDS = {"here", "enemy", "look", "loot", "danger"};
    static final String[] KIND_NAMES = {"Here", "Enemy", "Look", "Loot", "Danger"};
    static final int PINGS_EACH = 3;

    static final class Member {
        final String id, name;
        final UUID uuid;
        final boolean online;
        final int slot;
        Member(String id, String name, boolean online, int slot) {
            this.id = id; this.name = name; this.online = online; this.slot = slot; uuid = uuid(id);
        }
    }
    static final class Invite {
        final String party, id, name;
        final long until;
        Invite(String party, String id, String name, long until) { this.party = party; this.id = id; this.name = name; this.until = until; }
    }
    static final class Ping {
        final Member from;
        final String realm;
        final int n, dim, kind;
        final double x, y, z;
        final long born;
        long metres = -1;
        String label;
        Ping(Member from, int n, String realm, int dim, double x, double y, double z, int kind, long born) {
            this.from = from; this.n = n; this.realm = realm; this.dim = dim; this.x = x; this.y = y; this.z = z; this.kind = kind; this.born = born;
        }
    }

    /** Where a member says they are. Moves smoothly between two messages. */
    static final class Spot {
        static final long LIFE = 12_000_000_000L, STEP = 1_100_000_000L;
        final Member from;
        final String realm;
        final int dim;
        final long age, born;
        final double x, y, z, x0, y0, z0;
        String label;
        long metres = -1;
        Spot(Member from, String realm, int dim, long age, double x, double y, double z, Spot last, long now) {
            this.from = from; this.realm = realm; this.dim = dim; this.age = age; this.x = x; this.y = y; this.z = z; born = now;
            double k = last == null || last.dim != dim || !last.realm.equals(realm) ? -1 : last.along(now);
            double px = k < 0 ? x : last.x0 + (last.x - last.x0) * k, py = k < 0 ? y : last.y0 + (last.y - last.y0) * k, pz = k < 0 ? z : last.z0 + (last.z - last.z0) * k;
            boolean jump = (px - x) * (px - x) + (py - y) * (py - y) + (pz - z) * (pz - z) > 40 * 40;
            x0 = jump ? x : px; y0 = jump ? y : py; z0 = jump ? z : pz;
        }
        double along(long now) { return Math.max(0, Math.min(1, (now - born) / (double) STEP)); }
        /** Worlds behind one address have different ages. The same world has the same age for everyone in it, give or take some lag. */
        boolean here(String realm, int dim, long worldAge, long now) {
            return now - born < LIFE && this.dim == dim && this.realm.equals(realm) && Math.abs(age + (now - born) / 50_000_000L - worldAge) <= 200;
        }
    }

    /** The service passes positions on. An older one would take them for bad messages. */
    boolean spotsPassed;
    final java.util.Map<String, Spot> spots = new java.util.HashMap<>();
    String id = "", leader = "";
    Member[] members = new Member[0];
    final List<Invite> invites = new ArrayList<>();
    final List<Ping> pings = new ArrayList<>();

    static UUID uuid(String hex) {
        return new UUID(Long.parseUnsignedLong(hex.substring(0, 16), 16), Long.parseUnsignedLong(hex.substring(16), 16));
    }
    boolean active() { return members.length != 0; }
    Member member(String id) { for (Member m : members) if (m.id.equals(id)) return m; return null; }
    Member member(UUID id, String name) {
        for (Member m : members) if (m.uuid.equals(id) || m.name.equals(name)) return m;
        return null;
    }
    void clear() { id = leader = ""; members = new Member[0]; invites.clear(); pings.clear(); spots.clear(); spotsPassed = false; }

    void add(Ping ping) {
        int mine = 0;
        for (int i = pings.size() - 1; i >= 0; i--) if (pings.get(i).from.id.equals(ping.from.id) && ++mine >= PINGS_EACH) pings.remove(i);
        pings.add(ping);
    }
    void expire(long now, long life) {
        for (int i = pings.size() - 1; i >= 0; i--) if (now - pings.get(i).born >= life) pings.remove(i);
        for (int i = invites.size() - 1; i >= 0; i--) if (now - invites.get(i).until >= 0) invites.remove(i);
    }

    private static String text(JsonObject o, String key, String pattern) {
        String value = o.get(key).getAsString();
        if (!value.matches(pattern)) throw new IllegalArgumentException(key);
        return value;
    }
    private static final String ID = "[0-9a-f]{32}", NAME = "[A-Za-z0-9_]{1,16}";

    private Invite invite(JsonObject o, long now) {
        return new Invite(text(o, "party", ID), text(o, "id", ID), text(o, "name", NAME), now + Math.min(600, o.get("seconds").getAsInt()) * 1_000_000_000L);
    }
    private void party(JsonElement value) {
        if (value == null || value.isJsonNull()) { id = leader = ""; members = new Member[0]; pings.clear(); spots.clear(); return; }
        JsonObject o = value.getAsJsonObject();
        JsonArray rows = o.getAsJsonArray("members");
        if (rows.size() < 1 || rows.size() > 16) throw new IllegalArgumentException("members");
        Member[] next = new Member[rows.size()];
        for (int i = 0; i < next.length; i++) {
            JsonObject m = rows.get(i).getAsJsonObject();
            next[i] = new Member(text(m, "id", ID), text(m, "name", NAME), m.get("online").getAsBoolean(), i);
        }
        id = text(o, "id", ID); leader = text(o, "leader", ID); members = next;
        for (int i = pings.size() - 1; i >= 0; i--) if (member(pings.get(i).from.id) == null) pings.remove(i);
        spots.keySet().removeIf(who -> member(who) == null);
        for (int i = invites.size() - 1; i >= 0; i--) if (invites.get(i).party.equals(id)) invites.remove(i);
    }

    /** Applies one message. Returns a line for the player's chat, or null. Anything malformed is ignored. */
    String apply(JsonObject o, String self, Collection<String> blocks, long now) {
        try {
            switch (o.get("t").getAsString()) {
                case "ready":
                    party(o.get("party"));
                    spotsPassed = o.has("at");
                    invites.clear();
                    for (JsonElement e : o.getAsJsonArray("invites")) {
                        Invite i = invite(e.getAsJsonObject(), now);
                        if (!blocks.contains(i.id)) invites.add(i);
                    }
                    return null;
                case "party": {
                    Member[] old = members;
                    party(o.get("party"));
                    if (members.length == 0) {
                        String why = o.has("why") ? o.get("why").getAsString() : "";
                        return old.length == 0 ? null : why.equals("kicked") ? "You were removed from the party." : why.equals("away") ? "You were away too long and left the party." : "You left the party.";
                    }
                    StringBuilder line = new StringBuilder();
                    if (old.length != 0) {
                        for (Member m : members) if (Arrays.stream(old).noneMatch(x -> x.id.equals(m.id))) line.append(m.name).append(" joined the party. ");
                        for (Member m : old) if (member(m.id) == null) line.append(m.name).append(" left the party. ");
                    } else if (members.length > 1) line.append("You joined the party.");
                    return line.length() == 0 ? null : line.toString().trim();
                }
                case "invite": {
                    Invite next = invite(o, now);
                    if (blocks.contains(next.id)) return null;
                    boolean again = invites.removeIf(i -> i.party.equals(next.party));
                    invites.add(next);
                    return again ? null : next.name + " invited you to a party.";
                }
                case "uninvite":
                    invites.removeIf(i -> i.party.equals(o.get("party").getAsString()));
                    return null;
                case "invited":
                    return "Invite sent. " + text(o, "name", NAME) + " will see it if they are online with Party on.";
                case "chat": {
                    Member from = member(o.get("from").getAsString());
                    if (from == null || blocks.contains(from.id)) return null;
                    String said = o.get("text").getAsString().replaceAll("[\\p{C}\u00a7]", "");
                    return said.isEmpty() || said.length() > 200 ? null : "\u00a7c" + from.name + "\u00a7r: " + said;
                }
                case "ping": {
                    Member from = member(o.get("from").getAsString());
                    int kind = Arrays.asList(KINDS).indexOf(o.get("kind").getAsString());
                    if (from == null || kind < 0 || from.id.equals(self) || blocks.contains(from.id)) return null;
                    add(new Ping(from, o.get("n").getAsInt(), text(o, "realm", "[0-9a-f]{64}"), o.get("dim").getAsInt(),
                        o.get("x").getAsInt() + .5, o.get("y").getAsInt(), o.get("z").getAsInt() + .5, kind, now));
                    return null;
                }
                case "at": {
                    Member from = member(o.get("from").getAsString());
                    if (from == null || from.id.equals(self) || blocks.contains(from.id)) return null;
                    double x = o.get("x").getAsInt() + .5, y = o.get("y").getAsInt(), z = o.get("z").getAsInt() + .5;
                    spots.put(from.id, new Spot(from, text(o, "realm", "[0-9a-f]{64}"), o.get("dim").getAsInt(), o.get("w").getAsLong(), x, y, z, spots.get(from.id), now));
                    return null;
                }
                case "error":
                    switch (o.get("code").getAsString()) {
                        case "slow": return "Too fast. Wait a moment.";
                        case "leader": return "Only the party leader can do that.";
                        case "full": return "The party is full.";
                        case "expired": return "That invite is no longer valid.";
                        case "self": return "You cannot invite yourself.";
                        default: return null;
                    }
                default: return null;
            }
        } catch (RuntimeException malformed) { return null; }
    }
}
