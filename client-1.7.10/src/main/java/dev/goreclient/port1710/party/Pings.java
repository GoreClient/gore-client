package dev.goreclient.port1710.party;

import com.google.gson.JsonObject;
import dev.goreclient.port1710.studio.StudioConfig.Mod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.render.TextRenderer;
import net.minecraft.client.render.Window;
import net.minecraft.client.sound.instance.SimpleSoundInstance;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.client.resource.Identifier;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.HitResult;
import net.minecraft.world.HitResult__Type;

/**
 * Marks the block the player is looking at for their party. A ping is a fixed place: it is never aimed at, attached to
 * or moved with a player or any other entity, and it is refused while spectating.
 * Limits and ping kinds follow PolyPlus by Polyfrost (GPL-3.0); the code is Gore's own.
 */
public final class Pings {
    private static final int REACH = 128, LIMIT = 6;
    private static final long WINDOW = 4_000_000_000L;
    private static final Identifier SOUND = new Identifier("note.pling");
    private static final long[] sent = new long[LIMIT];
    private static int next, count, choice;
    private static boolean held;

    private Pings() {}

    static long life() { return Mod.PING.get(0) * 1_000_000_000L; }
    static boolean showing() { return Mod.PING.enabled && !state().pings.isEmpty(); }
    private static PartyState state() { return Party.state; }

    /** Every frame from StudioInput while the module is on. Hold to choose a kind with the wheel, release to send. */
    public static void key(Minecraft game, boolean playable, boolean down, boolean edge) {
        if (!down && !held) return;
        if (!playable || !Party.inParty()) { held = false; return; }
        if (edge) { held = true; choice = 0; return; }
        if (down || !held) return;
        held = false;
        place(game, choice);
    }
    /** Middle mouse is also pick block. A press is one or the other: a ping while in a party on a server, else pick block. */
    public static boolean takesPick(Minecraft game) {
        return Mod.PING.enabled && Party.inParty() && Party.realm(game) != null
            && dev.goreclient.port1710.studio.SecondKeys.matches(game.options.pickItemKey, dev.goreclient.port1710.studio.StudioInput.Action.PING.key);
    }
    public static boolean wheel(int delta) {
        if (!held || delta == 0) return false;
        choice = Math.floorMod(choice + (delta > 0 ? -1 : 1), PartyState.KINDS.length);
        return true;
    }

    /** Spectators see more than living players may tell them. Many servers use hidden, flying players instead of the real mode. */
    static boolean watching(PlayerEntity p) { return p.abilities.canFly && !p.abilities.creativeMode; }

    /** The free block touching the face the player looks at, or null. Entities are ignored on purpose. */
    static int[] target(Minecraft game) {
        // Your own position is at eye height in this version. The search changes the start point it is given.
        Vec3d eye = game.player.getPosition(1), look = game.player.getLookVector(1);
        double reach = Math.min(REACH, game.options.viewDistance * 16);
        HitResult hit = game.world.rayTrace(eye, eye.add(look.x * reach, look.y * reach, look.z * reach), false, true, false);
        if (hit == null || hit.type != HitResult__Type.BLOCK) return null;
        int f = hit.face;
        return new int[]{hit.x + (f == 5 ? 1 : f == 4 ? -1 : 0), hit.y + (f == 1 ? 1 : f == 0 ? -1 : 0), hit.z + (f == 3 ? 1 : f == 2 ? -1 : 0)};
    }

    private static void place(Minecraft game, int kind) {
        PlayerEntity me = game.player;
        if (game.camera != me) return;
        if (watching(me)) { Party.say(game, "Pings are off while spectating."); return; }
        String realm = Party.realm(game);
        PartyState.Member self = state().member(Party.self());
        if (realm == null || self == null) { Party.say(game, "Pings work on servers only."); return; }
        long now = System.nanoTime();
        if (sent[next] != 0 && now - sent[next] < WINDOW) { Party.say(game, "Too many pings. Wait a moment."); return; }
        int[] at = target(game);
        if (at == null) { Party.say(game, "Nothing in reach to ping."); return; }
        JsonObject m = Party.message("ping");
        m.addProperty("n", ++count); m.addProperty("realm", realm); m.addProperty("dim", game.world.dimension.id);
        m.addProperty("x", at[0]); m.addProperty("y", at[1]); m.addProperty("z", at[2]); m.addProperty("kind", PartyState.KINDS[kind]);
        if (!Party.send(m)) { Party.say(game, Party.note()); return; }
        sent[next] = now; next = (next + 1) % LIMIT;
        state().add(new PartyState.Ping(self, count, realm, game.world.dimension.id, at[0] + .5, at[1], at[2] + .5, kind, now));
        sound(game, 1.6F);
    }

    static void received(Minecraft game, PartyState.Ping before) {
        PartyState.Ping last = state().pings.isEmpty() ? null : state().pings.get(state().pings.size() - 1);
        if (last != before && last != null && Mod.PING.enabled && visible(game, last, Party.realm(game))) sound(game, last.kind == 1 || last.kind == 4 ? .8F : 1.2F);
    }
    private static void sound(Minecraft game, float pitch) {
        if (Mod.PING.get(2) != 0) game.getSoundManager().play(SimpleSoundInstance.of(SOUND, pitch));
    }

    /** Only on the same server and dimension, and only while the sender is in this server's player list. One address can hold many worlds. */
    static boolean visible(Minecraft game, PartyState.Ping p, String realm) {
        if (realm == null || !realm.equals(p.realm) || game.world == null || game.world.dimension.id != p.dim) return false;
        return p.from.id.equals(Party.self()) || listed(game, p.from);
    }

    /** This version's player list has names only, and servers may color them. */
    private static boolean listed(Minecraft game, PartyState.Member who) {
        if (game.getNetworkHandler() == null) return false;
        for (Object row : game.getNetworkHandler().onlinePlayers) {
            String name = ((net.minecraft.client.network.PlayerInfo) row).name;
            if (name != null && name.replaceAll("\u00a7.", "").equals(who.name)) return true;
        }
        for (Object row : game.world.players) if (who.uuid.equals(((PlayerEntity) row).getUuid())) return true;
        return false;
    }

    /** Kind picker under the crosshair, only while the key is held. */
    public static void hud(Minecraft game, TextRenderer text) {
        if (!held || !Mod.PING.enabled) return;
        Window window = new Window(game,game.width,game.height);
        int width = 0;
        for (String n : PartyState.KIND_NAMES) width += text.getWidth(n) + 10;
        int x = (window.getWidth() - width) / 2, y = window.getHeight() / 2 + 18;
        net.minecraft.client.gui.GuiElement.fill(x - 1, y - 1, x + width + 1, y + 14, 0xd0080607);
        for (int i = 0; i < PartyState.KIND_NAMES.length; i++) {
            int w = text.getWidth(PartyState.KIND_NAMES[i]) + 10;
            if (i == choice) net.minecraft.client.gui.GuiElement.fill(x, y + 12, x + w, y + 13, PartyMarkers.kindColor(i));
            text.drawWithShadow(PartyState.KIND_NAMES[i], x + 5, y + 2, i == choice ? 0xfff2f4f6 : 0xff8d8386);
            x += w;
        }
    }
}
