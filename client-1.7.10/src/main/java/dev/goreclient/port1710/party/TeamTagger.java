package dev.goreclient.port1710.party;

import dev.goreclient.port1710.studio.StudioConfig.Mod;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.scoreboard.team.AbstractTeam;
import net.minecraft.scoreboard.team.Team;
import net.minecraft.util.math.Vec3d;

/**
 * Colored marker over teammates: party members, the server's own team, and players marked by hand.
 * Party members have agreed to be shown. Where the server no longer sends them, they tell each other where they are
 * through the party service, only while both have this on. Some servers send where teammates are, see ServerTeam. Everyone else comes from what the server sent and is hidden
 * behind blocks like any other part of the world.
 */
public final class TeamTagger {
    static final int NONE = -1, PARTY = 0, TEAM = 1, MARKED = 2;
    private static final int RANGE = 64, LARGEST_TEAM = 16;   // RANGE: how far a player can be marked by looking at them
    private static final long SECOND = 1_000_000_000L;
    private static long told;
    private static double toldX, toldY, toldZ;
    private static final NameList marks = new NameList("team-marks.txt", 64);

    private TeamTagger() {}

    static boolean showing(Minecraft game) { return Mod.TEAM_TAGGER.enabled && game.world != null; }

    /** Vanilla shows no name for these players, so they get no marker either. */
    static boolean shown(Minecraft game, PlayerEntity p) {
        return p != game.player && p.isAlive() && !p.isInvisible();
    }

    /** Past the server's own range, party members with this on see each other. One switch for both directions. */
    static boolean far() { return Mod.TEAM_TAGGER.enabled && Mod.TEAM_TAGGER.get(0) != 0 && Mod.TEAM_TAGGER.get(8) != 0; }

    /** Every tick. Tells the party where you are: once a second while someone of it is in the same world, else every ten seconds. */
    static void share(Minecraft game) {
        PlayerEntity me = game.player;
        if (!far() || !Party.state.spotsPassed || game.world == null || me == null || !company()) return;
        String realm = Party.realm(game);
        if (realm == null || !me.isAlive() || me.isInvisible() || Pings.watching(me) || me.y < -64 || me.y > 320) return;
        long now = System.nanoTime(), since = now - told;
        if (told != 0 && since < SECOND) return;
        int dim = game.world.dimension.id;
        long age = game.world.getTime();
        boolean near = false;
        for (PartyState.Spot s : Party.state.spots.values()) near |= s.here(realm, dim, age, now);
        double dx = me.x - toldX, dy = me.y - toldY, dz = me.z - toldZ;
        if (told != 0 && since < (!near ? 10 : dx * dx + dy * dy + dz * dz < 1 ? 5 : 1) * SECOND) return;
        com.google.gson.JsonObject m = Party.message("at");
        m.addProperty("realm", realm); m.addProperty("dim", dim); m.addProperty("w", Math.max(0, age));
        m.addProperty("x", floor(me.x)); m.addProperty("y", floor(me.y - 1.62)); m.addProperty("z", floor(me.z));
        Party.quietly(m);
        told = now; toldX = me.x; toldY = me.y; toldZ = me.z;
    }
    private static int floor(double v) { return (int) Math.floor(v); }
    private static boolean company() {
        for (PartyState.Member m : Party.state.members) if (m.online && !m.id.equals(Party.self())) return true;
        return false;
    }
    /** The game has this player itself, so their own position counts, and whether they may be seen. */
    static boolean loaded(Minecraft game, PartyState.Member who) {
        for (Object row : game.world.players) if (who.uuid.equals(((PlayerEntity) row).getUuid()) || who.name.equals(((PlayerEntity) row).getName())) return true;
        return false;
    }

    static int relation(Minecraft game, PlayerEntity p) {
        Mod cfg = Mod.TEAM_TAGGER;
        String name = p.getName();
        if (cfg.get(0) != 0 && Party.inParty() && Party.state.member(p.getUuid(), name) != null) return PARTY;
        if (!marks.isEmpty() && marks.has(name.toLowerCase(Locale.ROOT))) return MARKED;
        if (ServerTeam.team() && ServerTeam.of(p) != null) return TEAM;
        if (cfg.get(1) != 0 && sameTeam(game.player.getScoreboardTeam(), p.getScoreboardTeam())) return TEAM;
        return NONE;
    }
    /** Lobbies and free-for-all games often put everyone in one team for name colors. That is not a team. */
    static boolean sameTeam(AbstractTeam mine, AbstractTeam theirs) {
        return mine != null && theirs != null && mine.isAlliedTo(theirs) && mine instanceof Team && ((Team) mine).getMembers().size() <= LARGEST_TEAM;
    }

    /** Marks or unmarks the player under the crosshair. Needs a clear line of sight. */
    public static void toggle(Minecraft game) {
        PlayerEntity me = game.player, best = null;
        Vec3d eye = me.getPosition(1), look = me.getLookVector(1), end = eye.add(look.x * RANGE, look.y * RANGE, look.z * RANGE);
        double nearest = Double.MAX_VALUE;
        for (Object row : game.world.players) {
            PlayerEntity p = (PlayerEntity) row;
            if (!shown(game, p)) continue;
            net.minecraft.world.HitResult hit = p.shape.grown(.3, .3, .3).clip(eye, end);
            if (hit == null) continue;
            double d = eye.distanceTo(hit.facePos);
            if (d < nearest && me.canSee(p)) { nearest = d; best = p; }
        }
        if (best == null) { Party.say(game, "Look at a player to mark them."); return; }
        String name = best.getName(), key = name.toLowerCase(Locale.ROOT);
        if (marks.has(key)) Party.say(game, marks.remove(key) ? name + " is no longer marked." : "Could not save the mark.");
        else Party.say(game, name.matches("[A-Za-z0-9_]{1,16}") && marks.add(key, name) ? name + " is marked." : "Could not mark this player.");
    }

    public static String add(String name) {
        name = name.trim();
        if (!name.matches("[A-Za-z0-9_]{1,16}")) return "Enter a Minecraft name.";
        return marks.add(name.toLowerCase(Locale.ROOT), name) ? name + " is marked." : "The list is full or could not be saved.";
    }
    public static List<Party.Row> rows() {
        List<Party.Row> out = new ArrayList<>();
        for (Map.Entry<String, String> e : marks.entries())
            out.add(new Party.Row(e.getValue(), "Marked", dev.goreclient.port1710.studio.StudioColors.argb(Mod.TEAM_TAGGER.get(6)), "Remove", (Runnable) () -> marks.remove(e.getKey())));
        return out;
    }
}
