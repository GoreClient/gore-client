package dev.goreclient.port1710.clips;

import dev.goreclient.port1710.hud.HudOverlay;
import dev.goreclient.port1710.hud.HudProfiles;
import dev.goreclient.port1710.studio.StudioConfig.Mod;
import dev.goreclient.port1710.studio.StudioInput;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.living.player.LocalClientPlayerEntity;
import net.minecraft.client.options.GameOptions;
import net.minecraft.client.options.KeyBinding;
import net.minecraft.client.sound.instance.SoundInstance;
import net.minecraft.entity.Entity;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.text.LiteralText;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

/** Writes down what you do yourself: the server never sends that back. This part is different for each game version. */
public final class Moment {
    static final boolean MODERN = false;
    /** What only the moment itself can say: everything else on the HUD is worked out again from the clip. */
    private static final HudProfiles.Widget[] SAID = {HudProfiles.Widget.FPS, HudProfiles.Widget.PING, HudProfiles.Widget.CPS,
        HudProfiles.Widget.REACH, HudProfiles.Widget.SATURATION, HudProfiles.Widget.SPRINT, HudProfiles.Widget.SERVER,
        HudProfiles.Widget.SESSION, HudProfiles.Widget.CLOCK, HudProfiles.Widget.HEAP, HudProfiles.Widget.PARTY};
    static final int SNEAK = 1, SPRINT = 2, GROUND = 4, SWING = 8, USING = 16, FLYING = 32;
    private static final ItemStack[] had = new ItemStack[40];
    private static LocalClientPlayerEntity whose;

    private Moment() {}
    public static boolean sameVersion() { return MODERN; }

    static KeyBinding[] keys(GameOptions o) {
        return new KeyBinding[]{o.forwardKey, o.leftKey, o.backKey, o.rightKey, o.jumpKey, o.sneakKey, o.sprintKey, o.attackKey, o.useKey};
    }

    /** At the end of every game tick. */
    public static void tick(Minecraft game) {
        if (Replay.active()) return;
        boolean was = Clips.on();
        Clips.set(Mod.CLIPS.enabled, Mod.CLIPS.get(0) * 20, Mod.CLIPS.get(1) == 1);
        LocalClientPlayerEntity me = game.player;
        if (me == null || game.world == null) {
            Voice.stop();
            if (wanted != null) { Runnable now = wanted; wanted = null; now.run(); }
            Clips.finish();
            whose = null;
            return;
        }
        if (!Clips.on()) { whose = null; Voice.stop(); return; }
        if (me != whose || !was) {
            whose = me;
            java.util.Arrays.fill(had, null);
            seen.clear();
            Clips.forgetHud();
            for (int i = 0; i < had.length; i++) slot(me, i);
            Clips.hud("*me", me.getGameProfile().getId() + " " + me.getGameProfile().getName());
        }
        Clips.self(state(game, me));
        if (Clips.goesOn() && Clips.ready()) { Clips.startRecording(place(game), recordings(game)); say("The recording goes on here."); }
        Voice.tick(Mod.CLIPS.get(2) == 1 && !Clips.paused());
        fight(game, me);
        others(game, me);
        for (int i = 0; i < had.length; i++) if (!ItemStack.matches(had[i], item(me, i))) slot(me, i);
        long now = System.nanoTime();
        for (HudProfiles.Widget widget : SAID) if (HudProfiles.get().enabled(widget)) Clips.hud(widget.name(), HudOverlay.said(widget, game, me, now));
    }

    private static final java.util.Map<Object, byte[]> seen = new java.util.WeakHashMap<>();
    /** The other players as they are on your screen. Worked out from the packets again they would be a little off. */
    private static void others(Minecraft game, PlayerEntity me) {
        for (Object one : game.world.players) {
            PlayerEntity p = (PlayerEntity) one;
            if (p == me) continue;
            byte[] now = new Rec.Out().i32(p.getNetworkId()).f64(p.x).f64(p.y).f64(p.z).f32(p.yaw).f32(p.pitch).f32(p.bodyYaw).f32(p.headYaw)
                .f32(p.walkAnimationProgress).f32(p.walkAnimationSpeed).f32(p.attackAnimationProgress).f32(p.lastBodyYaw).f32(p.lastHeadYaw)
                .u8(p.damagedTimer).u8(p.deathTicks).u8(p.armSwingingTicks).u8((p.onGround ? GROUND : 0) | (p.armSwinging ? SWING : 0)).done();
            if (java.util.Arrays.equals(now, seen.get(p))) continue;
            seen.put(p, now);
            Clips.add(Rec.OTHER, now);
        }
    }

    private static ItemStack item(PlayerEntity me, int i) { return i < 36 ? me.inventory.items[i] : me.inventory.armor[i - 36]; }
    private static void slot(PlayerEntity me, int i) {
        ItemStack stack = item(me, i);
        had[i] = stack == null ? null : stack.copy();
        ByteBuf to = Unpooled.buffer();
        to.writeByte(i);
        new PacketByteBuf(to).writeItem(stack);
        byte[] data = new byte[to.readableBytes()];
        to.readBytes(data);
        to.release();
        Clips.slot(data);
    }

    private static byte[] state(Minecraft game, LocalClientPlayerEntity p) {
        int pressed = 0, bit = 1;
        if (game.screen == null) for (KeyBinding key : keys(game.options)) { if (key.isPressed()) pressed |= bit; bit <<= 1; }
        return new Rec.Out().f64(p.x).f64(p.y).f64(p.z).f64(p.lastX).f64(p.lastY).f64(p.lastZ)
            .f32(p.yaw).f32(p.pitch).f32(p.bodyYaw).f32(p.headYaw).f32(p.walkDistance).f32(p.bob).f32(p.tilt)
            .f32(p.easedYaw).f32(p.easedPitch).f32(p.attackAnimationProgress).f32(p.walkAnimationSpeed).f32(p.walkAnimationProgress)
            .f32((float) (p.capeX - p.x)).f32((float) (p.capeY - p.y)).f32((float) (p.capeZ - p.z)).f32(p.portalTime)
            .u8(p.armSwingingTicks).u8((p.isSneaking() ? SNEAK : 0) | (p.isSprinting() ? SPRINT : 0) | (p.onGround ? GROUND : 0)
                | (p.armSwinging ? SWING : 0) | (p.hasItemInUse() ? USING : 0) | (p.abilities.flying ? FLYING : 0))
            .u8(p.inventory.selectedSlot).u8(game.options.perspective).i32(p.hasItemInUse() ? p.getItemUseTimer() : 0).i16(pressed).done();
    }

    /** A packet that is already taken apart, in a world of your own. */
    public static void local(Object connection, net.minecraft.network.packet.Packet packet) {
        if (!Clips.on()) return;
        Integer id = (Integer) net.minecraft.network.NetworkProtocol.PLAY.getS2CPackets().inverse().get(packet.getClass());
        if (id == null || !Clips.wanted(id)) return;
        ByteBuf to = Unpooled.buffer();
        try {
            PacketByteBuf out = new PacketByteBuf(to);
            out.writeVarInt(id);
            packet.write(out);
            byte[] data = new byte[to.readableBytes()];
            to.readBytes(data);
            Clips.packet(connection, data);
        } catch (Exception odd) { /* one packet less in the clip, the game goes on */ }
        finally { to.release(); }
    }

    /** From the network, before the game takes it apart. */
    public static void remote(Object connection, ByteBuf in) {
        if (!Clips.on()) return;
        byte[] data = new byte[in.readableBytes()];
        in.getBytes(in.readerIndex(), data);
        Clips.packet(connection, data);
    }

    public static void sound(SoundInstance sound) {
        if (!Clips.on() || sound.isLooping()) return;
        String name = sound.getLocation().toString();
        if (name.contains("gui.button")) return;
        Clips.add(Rec.SOUND, new Rec.Out().text(name).f32(sound.getVolume()).f32(sound.getPitch()).f32(sound.getX()).f32(sound.getY()).f32(sound.getZ())
            .u8("NONE".equals(sound.getAttenuationType().name()) ? 0 : 1).done());
    }

    public static void crit(Entity target, boolean enchanted) {
        if (Clips.on()) Clips.add(Rec.CRIT, new Rec.Out().i32(target.getNetworkId()).u8(enchanted ? 1 : 0).done());
    }

    /** After the game has drawn a picture. */
    public static void drawn(Minecraft game, float part) {
        LocalClientPlayerEntity p = game.player;
        if (!Clips.on() || p == null) return;
        Clips.view(part, p.lastYaw + (p.yaw - p.lastYaw) * part, p.lastPitch + (p.pitch - p.lastPitch) * part, StudioInput.magnification());
        if (Clips.bare() && game.screen == null) Clips.cover(pixels(game), game.width, game.height);
        if (wanted != null) { Runnable now = wanted; wanted = null; now.run(); }
    }
    private static Runnable wanted;

    // ---- the keys

    public static void clip(Minecraft game) {
        if (!check(game)) return;
        int ticks = Clips.keep();
        want(() -> save(game, 0, ticks));
    }
    public static void record(Minecraft game) {
        if (!check(game)) return;
        if (!Clips.recording()) { Clips.startRecording(place(game), recordings(game)); say("Recording. Press the key again to stop and save."); return; }
        int from = Clips.since();
        Clips.stopRecording();
        want(() -> save(game, from, 0));
    }
    /** Leaves out what happens until the key is pressed again. */
    public static void pause(Minecraft game) {
        if (!Clips.recording()) { say("Nothing is being recorded."); return; }
        boolean to = !Clips.paused();
        Clips.pause(to);
        say(to ? "Recording paused." : "Recording goes on.");
    }
    /** Puts a mark on the time line here. */
    public static void mark(Minecraft game) {
        if (!check(game)) return;
        Clips.mark(Source.KEY, "Mark");
        say("Marked.");
    }

    // ---- good moments, found by themselves

    private static Entity hit;
    private static int hitAt = -1000, combo, ticks, lastGood = -1000, saveAt = -1;
    private static int lastKind = -1, hurt;
    private static final java.util.Map<Object, Integer> hurts = new java.util.WeakHashMap<>();
    /** You hit someone. Whether it counted shows a little later. */
    public static void attacked(Entity target) { if (Clips.on() && target instanceof PlayerEntity) { hit = target; hitAt = ticks; } }

    private static void fight(Minecraft game, LocalClientPlayerEntity me) {
        ticks++;
        if (Mod.CLIPS.get(3) == 0) { combo = 0; saveAt = -1; return; }
        // Being hit ends a combo.
        if (me.damagedTimer > hurt) combo = 0;
        hurt = me.damagedTimer;
        if (hit instanceof PlayerEntity && hit.world == game.world) {
            PlayerEntity p = (PlayerEntity) hit;
            int before = hurts.getOrDefault(p, 0);
            if (p.damagedTimer > before && ticks - hitAt < 14 && ++combo == Math.max(2, Mod.CLIPS.get(4))) good(Source.COMBO, combo + " hit combo");
            hurts.put(p, p.damagedTimer);
            if (p.deathTicks == 1 && ticks - hitAt < 100) good(Source.KILL, "Kill");
        }
        if (ticks - hitAt > 60) combo = 0;
        if (saveAt >= 0 && ticks >= saveAt) { saveAt = -1; if (!Clips.recording()) clip(game); }
    }
    /** A line of chat. Servers say there who beat whom. */
    public static void said(String line) {
        Minecraft game = Minecraft.getInstance();
        if (!Clips.on() || Replay.active() || game.player == null || Mod.CLIPS.get(3) == 0) return;
        int kind = Source.won(line.replaceAll("\u00a7.", "").trim(), game.player.getGameProfile().getName());
        if (kind == Source.BED) good(kind, "Bed broken");
        else if (kind == Source.FINAL) good(kind, "Final kill");
        else if (kind == Source.KILL) good(kind, "Kill");
    }
    private static void good(int kind, String text) {
        // The body and the chat say the same thing, and the better word wins.
        if (ticks - lastGood < 40 && kind <= lastKind) return;
        lastGood = ticks; lastKind = kind;
        Clips.mark(kind, text);
        int how = Mod.CLIPS.get(3);
        if (Clips.recording() || !Clips.ready() || how < 2) return;
        if (how == 2) say(text + ". Press " + StudioInput.Action.CLIP.keyName() + " to keep it.");
        else if (saveAt < 0 || kind != Source.COMBO) saveAt = ticks + Mod.CLIPS.get(5) * 20;
    }
    private static void want(Runnable job) {
        Runnable first = wanted;
        wanted = first == null ? job : () -> { first.run(); job.run(); };
    }
    static void tooLong() {
        Minecraft game = Minecraft.getInstance();
        say("20 minutes is the longest one file can be, so a new one starts.");
        Clips.next();
    }
    private static boolean check(Minecraft game) {
        if (!Clips.on()) return false;
        if (Clips.ready()) return true;
        say("Clips starts when you next join a world or server.");
        return false;
    }

    private static ByteBuffer pixels(Minecraft game) {
        ByteBuffer pixels = BufferUtils.createByteBuffer(game.width * game.height * 4);
        GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 1);
        GL11.glReadPixels(0, 0, game.width, game.height, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixels);
        return pixels;
    }
    private static void save(Minecraft game, int from, int ticks) {
        ByteBuffer pixels = pixels(game);
        boolean recorded = from > 0;
        Clips.save(ticks, from, place(game), pixels, game.width, game.height, recorded ? recordings(game) : folder(game),
            file -> {
                String name = recorded ? Clips.joined(folder(game), file) : null;
                Library.limit(folder(game), Mod.CLIPS.get(6));
                game.executeTask(() -> say(name != null ? "Recording saved as the project " + name + "." : (recorded ? "Recording" : "Clip") + " saved (" + Clips.length(file.ticks) + "). Watch it in Mods, Clips."));
            },
            problem -> game.executeTask(() -> say(problem)));
    }
    private static String place(Minecraft game) {
        return game.isIntegratedServerRunning() ? "Singleplayer" : game.getCurrentServerEntry() == null ? "Server" : game.getCurrentServerEntry().ip;
    }
    public static Path folder(Minecraft game) { return game.gameDir.toPath().resolve("clips"); }

    static Path recordings(Minecraft game) { return folder(game).resolve("recordings"); }

    /** The field of view you have set. */
    static float fov(Minecraft game) { return Mod.FOV.enabled ? Mod.FOV.get(0) : game.options.fov; }

    /** The resource packs that are on, lowest first, by name. */
    static java.util.List<String> packs(Minecraft game) {
        java.util.List<String> out = new java.util.ArrayList<>();
        for (Object one : game.getResourcePacks().getSelectedPacks()) out.add(((net.minecraft.client.resource.pack.ResourcePacks__UnopenedPack) one).getName());
        return out;
    }
    /** All there are. */
    public static java.util.List<String> allPacks(Minecraft game) {
        game.getResourcePacks().reload();
        java.util.List<String> out = new java.util.ArrayList<>();
        for (Object one : game.getResourcePacks().getAvailablePacks()) out.add(((net.minecraft.client.resource.pack.ResourcePacks__UnopenedPack) one).getName());
        return out;
    }
    /** Puts others on for a while. What you chose yourself stays written down. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    static void packs(Minecraft game, java.util.List<String> names) {
        game.getResourcePacks().reload();
        java.util.List chosen = new java.util.ArrayList();
        for (String name : names) for (Object one : game.getResourcePacks().getAvailablePacks()) if (((net.minecraft.client.resource.pack.ResourcePacks__UnopenedPack) one).getName().equals(name)) chosen.add(one);
        game.getResourcePacks().setSelectedPacks(chosen);
        game.reloadResources();
    }

    static void say(String text) {
        Minecraft game = Minecraft.getInstance();
        if (game.gui != null && game.world != null) game.gui.getChat().addMessage(new LiteralText("\u00a74[Gore]\u00a7r " + text));
    }
}
