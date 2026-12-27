package dev.goreclient.port1710.party;

import com.google.gson.JsonObject;
import dev.goreclient.port1710.studio.GoreCloudCosmetics;
import dev.goreclient.port1710.studio.PresenceScope;
import dev.goreclient.port1710.studio.StudioConfig.Mod;
import java.net.URI;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.text.LiteralText;

/** Party module on the game thread. With the module off, every entry point is one boolean check. */
public final class Party {
    /** Used only with a party pass, and the account check hands those out only while the service is live. */
    private static final String ADDRESS = System.getProperty("gore.party.url", "wss://party.goreclient.com/v1/connect");
    static final PartyState state = new PartyState();
    private static final NameList blocks = new NameList("party-blocks.txt", 40);
    private static PartyLink link;
    private static PartyPass using;
    private static boolean wanted, open;
    /** Opened a tick later: the chat box closes whatever is on screen right after a line was sent. */
    private static boolean openPage;
    private static String selfId = "", note = "", queuedInvite;
    private static String realmParty, realmSource, realm;

    private Party() {}

    static boolean on() { return Mod.PARTY.enabled; }
    public static boolean inParty() { return on() && state.active(); }
    /** Last answer to something the player did, for the menu. */
    static String note() { return note; }
    static void clearNote() { note = ""; }
    static NameList blocks() { return blocks; }
    static String self() { return selfId; }
    static boolean leading() { return state.leader.equals(selfId); }

    static String status() {
        if (!on()) return "Party is off.";
        if (GoreCloudCosmetics.partyPass() == null) return GoreCloudCosmetics.checked() ? "Parties are not switched on yet." : "Checking your Minecraft account...";
        if (link == null) return "Not connected. Invite someone to start.";
        return link.status();
    }

    public static void tick(Minecraft game) {
        ServerTeam.tick(game);   // needs no party
        if (!on()) {
            if (link != null || state.active()) drop();
            return;
        }
        if (openPage) {
            openPage = false;
            if (game.world != null && game.screen == null) game.openScreen(dev.goreclient.port1710.gui.StudioScreen.people(null, true));
        }
        PartyPass pass = GoreCloudCosmetics.partyPass();
        if (link != null && (pass == null || using != pass)) { boolean again = wanted; drop(); wanted = again; }
        boolean invites = Mod.PARTY.get(0) != 0;
        if (link == null && pass != null && (invites || wanted)) connect(pass, invites);
        if (link != null) {
            if (open != invites) { open = invites; link.prefs(open, blocks.keys()); }
            for (JsonObject m; (m = link.poll()) != null; ) receive(game, m);
            if (queuedInvite != null && link.ready()) { String name = queuedInvite; queuedInvite = null; invite(name); }
            if (!invites && !wanted && !state.active() && link.ready()) drop();
        }
        TeamTagger.share(game);
        if (!state.pings.isEmpty() || !state.invites.isEmpty()) state.expire(System.nanoTime(), Pings.life());
    }

    private static void connect(PartyPass pass, boolean invites) {
        URI address;
        try { address = URI.create(ADDRESS); } catch (IllegalArgumentException bad) { return; }
        if (!PartySocket.allowed(address)) return;
        using = pass; selfId = pass.id; open = invites;
        link = new PartyLink(address, pass, invites, blocks.keys());
        link.start();
    }
    private static void drop() {
        if (link != null) link.stop();
        link = null; using = null; wanted = false; queuedInvite = null;
        state.clear();
    }

    static void receive(Minecraft game, JsonObject m) {
        PartyState.Ping before = state.pings.isEmpty() ? null : state.pings.get(state.pings.size() - 1);
        String type = m.has("t") ? m.get("t").getAsString() : "";
        String line = state.apply(m, selfId, blocks.keys(), System.nanoTime());
        if (type.equals("party") && !state.active()) wanted = false;
        if (type.equals("ping")) { Pings.received(game, before); return; }
        if (line == null) return;
        if (!type.equals("chat")) note = line;
        say(game, line);
    }

    static void say(Minecraft game, String line) {
        if (game.gui != null && game.world != null) game.gui.getChat().addMessage(new LiteralText("\u00a74[Party]\u00a7r " + line));
    }

    static JsonObject message(String type) { JsonObject m = new JsonObject(); m.addProperty("t", type); return m; }
    static boolean send(JsonObject m) {
        if (link != null && link.send(m)) return true;
        note = status().isEmpty() ? "Not sent. Try again." : status();
        return false;
    }

    /** Nothing to tell the player if this one does not go out. */
    static void quietly(JsonObject m) { if (link != null) link.send(m); }

    static void invite(String name) {
        name = name.trim();
        if (!name.matches("[A-Za-z0-9_]{1,16}")) { note = "Enter a Minecraft name."; return; }
        wanted = true;
        if (link == null || !link.ready()) { queuedInvite = name; note = status(); return; }
        JsonObject m = message("invite"); m.addProperty("name", name); send(m);
    }
    static void accept(PartyState.Invite i) { wanted = true; JsonObject m = message("accept"); m.addProperty("party", i.party); send(m); }
    static void decline(PartyState.Invite i) {
        JsonObject m = message("decline"); m.addProperty("party", i.party);
        if (send(m)) state.invites.remove(i);
    }
    static void leave() { if (send(message("leave"))) wanted = false; }
    static void kick(PartyState.Member who) { JsonObject m = message("kick"); m.addProperty("id", who.id); send(m); }
    static void lead(PartyState.Member who) { JsonObject m = message("lead"); m.addProperty("id", who.id); send(m); }
    static void block(String id, String name) {
        if (!blocks.add(id, name)) { note = "The block list is full or could not be saved."; return; }
        state.invites.removeIf(i -> i.id.equals(id));
        state.pings.removeIf(p -> p.from.id.equals(id));
        state.spots.remove(id);
        note = name + " is blocked.";
        if (link != null) link.prefs(open, blocks.keys());
    }
    static void unblock(String id) { if (blocks.remove(id) && link != null) link.prefs(open, blocks.keys()); }

    /** "/gp" opens the party page, "/gp text" talks to the party. Nothing else is taken from the player's chat. */
    public static boolean command(Minecraft game, String line) {
        if (!on() || !line.equals("/gp") && !line.startsWith("/gp ")) return false;
        String text = line.substring(3).trim();
        if (text.isEmpty()) { openPage = true; return true; }
        if (!state.active()) { say(game, "You are not in a party."); return true; }
        if (text.length() > 200) text = text.substring(0, 200);
        JsonObject m = message("chat"); m.addProperty("text", text);
        PartyState.Member me = state.member(selfId);
        say(game, send(m) ? "\u00a7c" + (me == null ? "You" : me.name) + "\u00a7r: " + text.replace("\u00a7", "") : note);
        return true;
    }

    /** Same party and same server address, without sending the address. Null where pings make no sense. */
    static String realm(Minecraft game) {
        String source = game.isSingleplayer() || game.getCurrentServerEntry() == null ? null : game.getCurrentServerEntry().ip;
        if (source == null || !state.active()) return null;
        if (!source.equals(realmSource) || !state.id.equals(realmParty)) {
            String scope = PresenceScope.scope(source);
            realmSource = source; realmParty = state.id;
            realm = scope == null ? null : PresenceScope.digest("gore:party:realm:v1:" + state.id + ":" + scope);
        }
        return realm;
    }

    /** HUD widget text: one line per member. */
    public static String hudText() {
        if (!inParty()) return "";
        StringBuilder out = new StringBuilder();
        for (PartyState.Member m : state.members) {
            if (out.length() != 0) out.append('\n');
            out.append(m.name);
            if (m.id.equals(state.leader)) out.append(" (leader)");
            if (!m.online) out.append(" (away)");
        }
        return out.toString();
    }

    /** One row in the Studio people pages. */
    public static final class Row {
        public final String title, detail;
        public final int color;
        public final String[] actions;
        private final Runnable[] runs;
        Row(String title, String detail, int color, Object... pairs) {
            this.title = title; this.detail = detail; this.color = color;
            actions = new String[pairs.length / 2]; runs = new Runnable[actions.length];
            for (int i = 0; i < actions.length; i++) { actions[i] = (String) pairs[i * 2]; runs[i] = (Runnable) pairs[i * 2 + 1]; }
        }
        public void run(int action) { runs[action].run(); }
    }

    public static java.util.List<Row> rows() {
        java.util.List<Row> out = new java.util.ArrayList<>();
        for (PartyState.Invite i : state.invites)
            out.add(new Row(i.name, "Invited you", 0xffef3030, "Join", (Runnable) () -> accept(i), "Decline", (Runnable) () -> decline(i),
                "Block", (Runnable) () -> { decline(i); block(i.id, i.name); }));
        for (PartyState.Member m : state.members) {
            String detail = (m.id.equals(state.leader) ? "Leader" : "Member") + (m.online ? "" : ", away");
            int color = PartyMarkers.memberColor(m.slot);
            Runnable stop = () -> block(m.id, m.name);
            if (m.id.equals(selfId)) out.add(new Row(m.name + " (you)", detail, color));
            else if (leading()) out.add(new Row(m.name, detail, color, "Make leader", (Runnable) () -> lead(m), "Kick", (Runnable) () -> kick(m), "Block", stop));
            else out.add(new Row(m.name, detail, color, "Block", stop));
        }
        for (Map.Entry<String, String> b : blocks.entries())
            out.add(new Row(b.getValue(), "Blocked", 0xff5b4a4d, "Unblock", (Runnable) () -> unblock(b.getKey())));
        return out;
    }
    public static String message() { String s = status(); return s.isEmpty() ? note : s; }
    public static void menuInvite(String name) { note = ""; invite(name); }
    public static void menuLeave() { note = ""; leave(); }
    public static boolean pendingInvites() { return on() && !state.invites.isEmpty(); }

}
