package gg.gore.client.clips;

import com.mojang.authlib.GameProfile;
import io.netty.buffer.Unpooled;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.living.player.ClientPlayerEntity;
import net.minecraft.client.entity.living.player.Input;
import net.minecraft.client.entity.living.player.LocalClientPlayerEntity;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.network.handler.ClientPlayNetworkHandler;
import net.minecraft.client.options.KeyBinding;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.sound.instance.SimpleSoundInstance;
import net.minecraft.client.sound.instance.SoundInstance;
import net.minecraft.entity.Entity;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.entity.particle.ParticleType;
import net.minecraft.item.ItemStack;
import net.minecraft.network.Connection;
import net.minecraft.network.NetworkProtocol;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.PacketFlow;
import net.minecraft.network.packet.Packet;
import net.minecraft.resource.Identifier;
import org.lwjgl.opengl.GL11;

/**
 * Plays a clip in a world of its own. The packets come from the file, the answers go nowhere, and the clock is not the real
 * one: a picture can be drawn for any moment, in any order, however long the drawing takes.
 */
public final class Replay {
    public static final int PLAYED = 0, BEHIND = 1, FRONT = 2, FREE = 3;
    private static Replay now;

    public final ClipFile file;
    public final Source source;
    private final Minecraft game;
    private final List<Rec> records;
    private final int[] first;
    private final float[] lookYaw, lookPitch, lookZoom;
    private final double[] lookAt;
    private final int lookCount;
    private final Map<String, String> hud = new HashMap<>();
    private final int oldPerspective;
    private final boolean oldHide;
    private ClientPlayNetworkHandler handler;
    private final GameProfile profile;
    private LocalClientPlayerEntity whose;
    private float[] before;
    private int pressed;
    private int done;
    private double clock;
    private boolean stepping, sounding, quiet, drawing;
    private int perspective;
    private ClientPlayerEntity flyer;
    /** The world was made again, so its map has to be built first. */
    boolean fresh;

    /** The piece that is shown: from where, and with what in the picture. */
    public Project.Part part = new Project.Part();
    /** Flying around by hand, whatever way the camera has. */
    public boolean flying;
    /** Who hears the sounds while a video is made. */
    public interface Ears { void sound(String name, float volume, float pitch, float x, float y, float z, boolean near); }
    public Ears ears;

    private Replay(Minecraft game, Source source) {
        this.game = game; this.source = source; file = source.file;
        oldPerspective = game.options.perspective; oldHide = game.options.hideGui;
        records = source.records; first = source.first; profile = source.profile;
        lookYaw = source.lookYaw; lookPitch = source.lookPitch; lookZoom = source.lookZoom; lookAt = source.lookAt; lookCount = source.looks;
    }
    /** Another player, as they were on screen in the live game. */
    private static final class Ghost { Entity body; double x, y, z; final float[] v = new float[9]; int hurt, death, swing, flags; }
    private final Map<Integer, Ghost> ghosts = new HashMap<>();
    private static float near(float last, float now) {
        return last + 360F * Math.round((now - last) / 360);
    }
    private void others(List<Rec> now) {
        Map<Integer, byte[]> fresh = new HashMap<>();
        for (Rec rec : now) {
            if (rec.type == Rec.OTHER) { byte[] data = rec.data(); fresh.put(new Rec.In(data).i32(), data); }
        }
        for (Integer id : fresh.keySet()) if (!ghosts.containsKey(id)) ghosts.put(id, new Ghost());
        for (java.util.Iterator<Map.Entry<Integer, Ghost>> i = ghosts.entrySet().iterator(); i.hasNext();) {
            Map.Entry<Integer, Ghost> one = i.next();
            Entity body = game.world.getEntity(one.getKey());
            Ghost g = one.getValue();
            byte[] data = fresh.get(one.getKey());
            if (!(body instanceof PlayerEntity) || body == game.player || data == null && body != g.body) { i.remove(); continue; }
            PlayerEntity p = (PlayerEntity) body;
            double x = g.x, y = g.y, z = g.z;
            float[] o = g.v.clone();
            if (data != null) {
                Rec.In in = new Rec.In(data);
                in.i32();
                g.x = in.f64(); g.y = in.f64(); g.z = in.f64();
                for (int k = 0; k < g.v.length; k++) g.v[k] = in.f32();
                g.hurt = in.u8(); g.death = in.u8(); g.swing = (byte) in.u8(); g.flags = in.u8();
            }
            if (body != g.body) { g.body = body; x = g.x; y = g.y; z = g.z; o = g.v.clone(); }
            p.setPosition(g.x, g.y, g.z);
            p.lastX = p.prevX = x; p.lastY = p.prevY = y; p.lastZ = p.prevZ = z;
            p.yaw = g.v[0]; p.lastYaw = near(o[0], g.v[0]); p.pitch = g.v[1]; p.lastPitch = near(o[1], g.v[1]);
            p.bodyYaw = g.v[2]; p.lastBodyYaw = near(data == null ? g.v[2] : g.v[7], g.v[2]);
            // The game turns a head at once and not over a tick, so this is not the last one seen.
            p.headYaw = g.v[3]; p.lastHeadYaw = near(data == null ? g.v[3] : g.v[8], g.v[3]);
            p.walkAnimationProgress = g.v[4]; p.walkAnimationSpeed = g.v[5]; p.lastWalkAnimationSpeed = o[5];
            p.attackAnimationProgress = g.v[6]; p.lastAttackAnimationProgress = o[6];
            p.damagedTimer = g.hurt; p.deathTicks = g.death; p.armSwingingTicks = g.swing;
            p.onGround = (g.flags & Moment.GROUND) != 0; p.armSwinging = (g.flags & Moment.SWING) != 0;
        }
    }
    // ---- opening and closing

    public static boolean active() { return now != null; }
    public static Replay current() { return now; }

    /** On the game's thread. Leaves the world or server you are in. */
    static Replay open(Minecraft game, Source source, double when) {
        if (now != null) now.close();
        Replay replay = new Replay(game, source);
        Clips.finish();
        if (game.world != null) { game.world.disconnect(); game.setWorld(null); }
        now = replay;
        try { replay.begin(source.before(when)); }
        catch (RuntimeException | Error failure) { replay.close(); throw failure; }
        return replay;
    }

    public void close() {
        if (now != this) return;
        now = null;
        game.options.perspective = oldPerspective;
        game.options.hideGui = oldHide;
        game.setWorld(null);
        clearChat();
    }

    /** What was said in the live game does not belong in the clip, and the other way round. What you typed yourself stays. */
    private void clearChat() {
        if (game.gui == null) return;
        List<Object> typed = new ArrayList<>(game.gui.getChat().getRecentMessages());
        game.gui.getChat().clear();
        for (Object line : typed) game.gui.getChat().addRecentMessage((String) line);
    }

    private void begin(Source.Start start) {
        if (game.world != null) game.setWorld(null);
        whose = null; before = null; pressed = 0; flyer = null;
        clearChat();
        hud.clear(); ghosts.clear(); java.util.Arrays.fill(items, null); owner = null;
        fresh = true;
        Nowhere connection = new Nowhere();
        handler = new ClientPlayNetworkHandler(game, null, connection, profile == null ? game.getSession().getProfile() : profile);
        connection.setListener(handler);
        List<Rec> all = start == null ? records.subList(0, first[1]) : java.util.Arrays.asList(start.records);
        quiet = true;
        try {
            for (Rec rec : all) if (rec.type == Rec.PACKET) apply(rec);
            if (game.player == null) throw new IllegalStateException("The clip does not say where it starts.");
            mine(all);
        } finally { quiet = false; }
        done = start == null ? 0 : start.tick;
        happened = first[Math.max(1, done)];
        clock = done;
    }

    /** A connection that ends here. */
    private static final class Nowhere extends Connection {
        Nowhere() { super(PacketFlow.CLIENTBOUND); }
        @Override public void send(Packet packet) { }
        @Override public void send(Packet packet, io.netty.util.concurrent.GenericFutureListener<? extends io.netty.util.concurrent.Future<? super Void>> a,
            io.netty.util.concurrent.GenericFutureListener<? extends io.netty.util.concurrent.Future<? super Void>>... b) { }
        @Override public void tick() { }
        @Override public boolean isConnected() { return true; }
        @Override public boolean isConnecting() { return false; }
        @Override public boolean isLocal() { return false; }
        @Override public void disconnect(net.minecraft.text.Text reason) { }
        @Override public void handleDisconnection() { }
        @Override public void disableAutoRead() { }
        @Override public java.net.SocketAddress getAddress() { return java.net.InetSocketAddress.createUnresolved("clip", 0); }
    }

    // ---- time

    public double clock() { return clock; }
    public int length() { return file.ticks; }

    /** Goes to a moment. Backwards means from the start again. */
    public void to(double when) { toward(when, Long.MAX_VALUE / 2); }

    /** The same for a while, so a long way in a long clip does not hold up the menu. True when it is there. */
    public boolean toward(double when, long nanos) {
        long from = System.nanoTime();
        when = Math.max(0, Math.min(file.ticks - .001, when));
        // Backwards, or far ahead: begin again at the last written down start before it.
        if (when < done || when - done > 200) {
            Source.Start start = source.before(when);
            if (when < done || start != null && start.tick > done + 200) begin(start);
        }
        boolean far = when - done > 2;
        quiet |= far;
        try {
            while (done < (int) when) {
                step();
                if (done < (int) when && System.nanoTime() - from > nanos) { clock = done; return false; }
            }
        } finally { if (far) quiet = false; }
        happen((when - done) * 250);
        clock = when;
        return true;
    }

    private void step() {
        happen(999);
        ready();
        stepping = true;
        try { game.tick(); } finally { stepping = false; }
        done++;
        mine(records.subList(first[done], first[done + 1]));
        happened = first[done];
    }

    private int happened;
    /** Everything that came in this tick until now. */
    private void happen(double until) {
        if (done > 0) for (; happened < first[done + 1]; happened++) {
            Rec rec = records.get(happened);
            if (rec.part > until) return;
            switch (rec.type) {
                case Rec.PACKET: apply(rec); break;
                case Rec.SOUND: if (!quiet || ears != null) sound(new Rec.In(rec.data())); break;
                case Rec.CRIT: {
                    Rec.In in = new Rec.In(rec.data());
                    Entity hit = game.world.getEntity(in.i32());
                    if (hit != null) game.particleManager.addEmitter(hit, in.u8() == 1 ? ParticleType.CRIT_MAGIC : ParticleType.CRIT);
                    break;
                }
                default:
            }
        }
    }

    private void apply(Rec rec) {
        byte[] data = rec.data();
        PacketByteBuf in = new PacketByteBuf(Unpooled.wrappedBuffer(data));
        try {
            int id = in.readVarInt();
            if (!Clips.wanted(id) && id != 2) return;
            @SuppressWarnings("unchecked")
            Packet<ClientPlayNetworkHandler> packet = (Packet<ClientPlayNetworkHandler>) (Packet<?>) NetworkProtocol.PLAY.createPacket(PacketFlow.CLIENTBOUND, id);
            if (packet == null) return;
            packet.read(in);
            packet.handle(handler);
        } catch (Exception odd) {
            // The live game can trip over the same packet and goes on as well.
            if (Boolean.getBoolean("gore.clips.log")) { System.err.println("[Gore] clip packet " + (data[0] & 255) + ": " + odd); odd.printStackTrace(); }
        }
    }

    /** A new body needs empty keys. It is made on joining and after a death. */
    private void ready() {
        LocalClientPlayerEntity p = game.player;
        if (p == null || p == whose) return;
        whose = p;
        p.input = new Input();
    }

    private final byte[][] items = new byte[40][];
    private LocalClientPlayerEntity owner;
    private void give(LocalClientPlayerEntity p, int slot) {
        PacketByteBuf in = new PacketByteBuf(Unpooled.wrappedBuffer(items[slot]));
        in.readByte();
        try {
            ItemStack stack = in.readItem();
            if (slot < 36) p.inventory.items[slot] = stack; else p.inventory.armor[slot - 36] = stack;
        } catch (Exception odd) { /* the slot stays as it was */ }
    }

    private void mine(List<Rec> now) {
        ready();
        LocalClientPlayerEntity p = game.player;
        if (p == null) return;
        others(now);
        byte[] state = null;
        for (Rec rec : now) {
            if (rec.type == Rec.SELF) state = rec.data();
            else if (rec.type == Rec.HUD) { Rec.In in = new Rec.In(rec.data()); hud.put(in.text(), in.text()); }
            else if (rec.type == Rec.SLOT) {
                int slot = rec.data()[0];
                if (slot < 0 || slot >= 40) continue;
                items[slot] = rec.data();
                if (p == owner) give(p, slot);
            }
        }
        // A new body, after dying or in another world, starts with empty hands.
        if (p != owner) { owner = p; for (int i = 0; i < 40; i++) if (items[i] != null) give(p, i); }
        if (state == null) return;
        Rec.In in = new Rec.In(state);
        double x = in.f64(), y = in.f64(), z = in.f64(), lx = in.f64(), ly = in.f64(), lz = in.f64();
        float[] v = new float[16];
        for (int i = 0; i < v.length; i++) v[i] = in.f32();
        float[] o = before == null ? v : before;
        before = v;
        p.setPosition(x, y, z);
        p.lastX = p.prevX = lx; p.lastY = p.prevY = ly; p.lastZ = p.prevZ = lz;
        p.velocityX = p.velocityY = p.velocityZ = 0;
        p.fallDistance = 0;
        p.yaw = v[0]; p.lastYaw = o[0]; p.pitch = v[1]; p.lastPitch = o[1];
        p.bodyYaw = v[2]; p.lastBodyYaw = near(o[2], v[2]); p.headYaw = v[3]; p.lastHeadYaw = near(o[3], v[3]);
        p.walkDistance = v[4]; p.lastWalkDistance = o[4]; p.bob = v[5]; p.lastBob = o[5]; p.tilt = v[6]; p.lastTilt = o[6];
        p.easedYaw = v[7]; p.lastEasedYaw = o[7]; p.easedPitch = v[8]; p.lastEasedPitch = o[8];
        p.attackAnimationProgress = v[9]; p.lastAttackAnimationProgress = o[9];
        p.walkAnimationSpeed = v[10]; p.lastWalkAnimationSpeed = o[10]; p.walkAnimationProgress = v[11];
        p.lastCapeX = lx + o[12]; p.lastCapeY = ly + o[13]; p.lastCapeZ = lz + o[14];
        p.capeX = x + v[12]; p.capeY = y + v[13]; p.capeZ = z + v[14];
        p.portalTime = v[15]; p.lastPortalTime = o[15];
        p.armSwingingTicks = (byte) in.u8();
        int flags = in.u8();
        p.input.sneaking = (flags & Moment.SNEAK) != 0;
        boolean sprint = (flags & Moment.SPRINT) != 0;
        if (p.isSprinting() != sprint) p.setSprinting(sprint);
        p.onGround = (flags & Moment.GROUND) != 0;
        p.armSwinging = (flags & Moment.SWING) != 0;
        p.abilities.flying = (flags & Moment.FLYING) != 0;
        p.inventory.selectedSlot = Math.max(0, Math.min(8, in.u8()));
        perspective = in.u8();
        int using = in.i32();
        ItemStack held = p.inventory.getSelectedItem();
        if ((flags & Moment.USING) == 0 || held == null) { if (p.hasItemInUse()) p.clearItemInUse(); }
        else if (p.getItemInUse() != held || p.getItemUseTimer() != using) p.setItemInUse(held, using);
        pressed = in.i16();
    }

    private void sound(Rec.In in) {
        String name = in.text();
        float volume = in.f32(), pitch = in.f32(), x = in.f32(), y = in.f32(), z = in.f32();
        boolean near = in.u8() == 1;
        if (ears != null) { ears.sound(name, volume, pitch, x, y, z, near); return; }
        // Slow motion makes them deep, as in a film.
        volume *= gain(name);
        pitch = (float) Math.max(.5, Math.min(2, pitch * part.speed));
        if (volume <= 0) return;
        sounding = true;
        try { game.getSoundManager().play(near ? new SimpleSoundInstance(new Identifier(name), volume, pitch, x, y, z) : SimpleSoundInstance.of(new Identifier(name), pitch)); }
        finally { sounding = false; }
    }
    private float gain(String name) {
        if (part.mute) return 0;
        net.minecraft.client.sound.SoundPool pool = game.getSoundManager().get(new Identifier(name));
        int group = pool == null || pool.getCategory() == null ? 0 : pool.getCategory().ordinal();
        return part.volume * part.volumes[Math.min(group, Project.VOICE - 1)];
    }

    // ---- what the rest of the game asks

    /** The game plays its own sounds for the same things again. Only the ones from the clip are right. */
    public static boolean mute(SoundInstance sound) {
        Replay r = now;
        return r != null && !r.sounding && (r.stepping || !sound.getLocation().getPath().startsWith("gui."));
    }
    /** No window of the clip may come up, and the game may not leave by itself. */
    public static boolean keepsScreen(Screen next) {
        Replay r = now;
        return r != null && !(next instanceof Ours);
    }
    /** Menus that may open over a clip. */
    public interface Ours {
        /** Moves the camera, seconds since the last picture. */
        default void moves(double seconds) {}
        /** Something between the picture and the menu, in the world: lines of a camera's way. */
        default void world() {}
        /** Where the picture goes in the window: x, y, width, height from the upper left corner, in pixels. Null for all of it. */
        default float[] stage() { return null; }
    }

    /** The game's own timer stands still, the clip's clock is used instead. */
    public static float part() { Replay r = now; return r == null ? 0 : (float) (r.clock - r.done); }

    public static String hud(String part) { Replay r = now; return r == null ? null : r.hud.get(part); }
    public static boolean pressed(KeyBinding key) {
        Replay r = now;
        if (r == null) return key.isPressed();
        int bit = 1;
        for (KeyBinding k : Moment.keys(r.game.options)) { if (k == key) return (r.pressed & bit) != 0; bit <<= 1; }
        return false;
    }
    public static float zoom(float live) {
        Replay r = now;
        if (r == null) return live;
        return r.drawing && r.part.view != FREE && r.lookCount > 0 ? r.mix(r.lookZoom) : 1;
    }
    public static boolean showsMe() { Replay r = now; return r != null && r.part.view == FREE && !tooClose(); }
    /** So close to your eyes the free camera would only see the inside of your head. */
    public static boolean tooClose() {
        Replay r = now;
        double[] at = r == null || r.part.view != FREE ? null : r.pose;
        if (at == null) return false;
        double[] e = r.eyes();
        double x = at[0] - e[0], y = at[1] - e[1], z = at[2] - e[2];
        return x * x + y * y + z * z < .7 * .7;
    }
    /** Left out of the picture, see {@link Project#PARTS}. */
    public static boolean hides(int what) { Replay r = now; return r != null && r.drawing && (r.part.hide & what) != 0; }
    /** One part of Gore's HUD. */
    public static boolean hides(String widget) { Replay r = now; return r != null && r.drawing && r.part.mods.contains(widget); }
    /** The bars of the game by their place in the layout of the Vanilla HUD mod. */
    public static boolean hidesBar(int group) {
        return now != null && hides(group == 9 ? Project.ACTION : group == 10 ? Project.TITLE : group == 11 ? Project.BOSS : Project.HOTBAR);
    }
    /** How far the picture is tilted. */
    public static float roll() { Replay r = now; return r == null || !r.drawing || r.pose == null ? 0 : (float) r.pose[5]; }
    /** Lets the editor draw into the world, right before the hand. */
    public static void lines() {
        Replay r = now;
        if (r == null || !r.drawing || r.part.view != FREE || Film.making() || !(Film.screen() instanceof Ours)) return;
        ((Ours) Film.screen()).world();
    }
    /** The field of view of the world, or what the game wants. */
    public static float fov(float live, boolean world) {
        Replay r = now;
        if (r == null || !r.drawing || !world) return live;
        if (r.pose != null) return (float) Math.max(1, Math.min(165, r.pose[6]));
        return r.part.fov > 0 ? Math.max(1, Math.min(165, live * r.part.fov / Moment.fov(r.game))) : live;
    }
    /** Shimmer and other things that follow the computer's clock follow the clip while a video is made. */
    public static long millis() { Replay r = now; return r == null || !r.drawing || !Film.making() ? -1 : 1_000_000 + (long) (r.clock * 50); }
    private static long asked;
    /** For parts of the HUD that only look again after a while: in a clip they look for every picture. */
    public static long nanos() { return now == null ? System.nanoTime() : (asked += 10_000_000_000L); }

    // ---- pictures

    private int spot;
    private float between;
    private void find() {
        if (lookCount == 0) return;
        int low = 0, high = lookCount - 1;
        while (low < high) { int mid = low + high + 1 >>> 1; if (lookAt[mid] <= clock) low = mid; else high = mid - 1; }
        spot = low;
        int next = Math.min(low + 1, lookCount - 1);
        between = next == low ? 0 : (float) Math.max(0, Math.min(1, (clock - lookAt[low]) / (lookAt[next] - lookAt[low])));
    }
    private float mix(float[] of) { float a = of[spot], b = of[Math.min(spot + 1, lookCount - 1)]; return a + (b - a) * between; }

    /** Where the camera is when it is not in the player. */
    private double[] pose;
    private double[] eyes() {
        PlayerEntity p = game.player;
        float d = part();
        find();
        return new double[]{p.lastX + (p.x - p.lastX) * d, p.lastY + (p.y - p.lastY) * d + p.getEyeHeight(), p.lastZ + (p.z - p.lastZ) * d,
            lookCount > 0 ? mix(lookYaw) : p.yaw, lookCount > 0 ? mix(lookPitch) : p.pitch};
    }
    /** Where the free camera stands by hand. */
    public double[] eye() {
        if (part.eye == null) {
            double[] e = eyes();
            double yaw = Math.toRadians(e[3]), pitch = Math.toRadians(e[4]), back = 3;
            part.eye = new double[]{e[0] + Math.sin(yaw) * Math.cos(pitch) * back, e[1] + Math.sin(pitch) * back + .4, e[2] - Math.cos(yaw) * Math.cos(pitch) * back, e[3], e[4], 0, 0};
        }
        return part.eye;
    }
    public double[] pose() {
        double fov = part.fov > 0 ? part.fov : Moment.fov(game);
        double[] way = flying && !Film.making() ? null : Project.camera(part, clock, this::eyes, fov);
        if (way != null) return way;
        double[] own = eye().clone();
        if (own[6] <= 0) own[6] = fov;
        return own;
    }

    /** One picture of this moment, without any menu, into whatever the game draws to now. */
    private Project.Part lit;
    private int litTime;
    public void draw(GameRenderer renderer) {
        PlayerEntity p = game.player;
        if (p == null || game.world == null) return;
        Screen screen = game.screen;
        int view = part.view, scale = game.options.guiScale;
        float delta = part(), yaw = p.yaw, pitch = p.pitch, lastYaw = p.lastYaw, lastPitch = p.lastPitch;
        pose = view == FREE ? pose() : null;
        if (lookCount > 0) {
            find();
            p.yaw = p.lastYaw = mix(lookYaw);
            p.pitch = p.lastPitch = mix(lookPitch);
        }
        game.options.perspective = view == PLAYED ? perspective : view == BEHIND ? 1 : view == FRONT ? 2 : 0;
        game.options.hideGui = !part.hud || view == FREE && !part.freeHud;
        game.options.guiScale = Film.scale(game, part.scale);
        Entity camera = game.getCamera();
        if (view == FREE) game.setCamera(flyer(p));
        game.screen = null;
        Film.screen = screen;
        drawing = true;
        Look own = new Look(part);
        if (part != lit || part.time != litTime) { lit = part; litTime = part.time; ((Light) renderer).gore$light(); }
        try { renderer.render(delta, System.nanoTime()); Layer.solid(game.width, game.height); }
        finally {
            own.back();
            drawing = false;
            game.screen = screen;
            if (view == FREE) game.setCamera(camera);
            game.options.perspective = oldPerspective;
            game.options.hideGui = oldHide;
            game.options.guiScale = scale;
            p.yaw = yaw; p.pitch = pitch; p.lastYaw = lastYaw; p.lastPitch = lastPitch;
        }
    }
    private Entity flyer(PlayerEntity p) {
        if (flyer == null || flyer.world != game.world) {
            flyer = new net.minecraft.client.entity.living.player.RemoteClientPlayerEntity(game.world, new GameProfile(new UUID(0x4000L, 1), "camera"));
            flyer.noClip = true;
        }
        double y = pose[1] - flyer.getEyeHeight();
        flyer.setPosition(pose[0], y, pose[2]);
        flyer.lastX = flyer.prevX = pose[0]; flyer.lastY = flyer.prevY = y; flyer.lastZ = flyer.prevZ = pose[2];
        flyer.yaw = flyer.lastYaw = flyer.headYaw = flyer.lastHeadYaw = (float) pose[3];
        flyer.pitch = flyer.lastPitch = (float) pose[4];
        // The hearts and the hotbar belong to whoever the camera is in.
        flyer.inventory.copy(p.inventory);
        return flyer;
    }
    /** From now on the camera is moved by hand, starting where it is. */
    public void startFlying() {
        if (flying || game.player == null || part.view != FREE) return;
        double[] here = pose();
        // A field of view that is not set for this camera stays the usual one.
        if (part.keys.isEmpty()) here[6] = eye()[6];
        part.eye = here;
        flying = true;
    }
    /** Moves the free camera. With walls it slides along them. */
    public void fly(double x, double y, double z, boolean walls) {
        double[] eye = eye();
        if (!walls) { eye[0] += x; eye[1] += y; eye[2] += z; return; }
        for (double left = 1; left > 1e-9;) {
            double far = Math.sqrt(x * x + y * y + z * z), piece = Math.min(left, far < .1 ? 1 : .1 / far);
            if (open(eye[0] + x * piece, eye[1], eye[2])) eye[0] += x * piece;
            if (open(eye[0], eye[1] + y * piece, eye[2])) eye[1] += y * piece;
            if (open(eye[0], eye[1], eye[2] + z * piece)) eye[2] += z * piece;
            left -= piece;
        }
    }
    private boolean open(double x, double y, double z) {
        double r = .12;
        return game.world.getBlockCollisions(new net.minecraft.util.math.Box(x - r, y - r, z - r, x + r, y + r, z + r)).isEmpty();
    }
    /** Where the sounds are heard from: x, y, z, yaw. */
    public double[] listener() { return part.view == FREE ? pose() : eyes(); }

    /** Takes the place of the game's own picture. */
    public static void frame(GameRenderer renderer) { Film.frame(renderer); }

    private static volatile Runnable later;
    /**
     * Runs at the start of the next picture. Not as a job of the game: its list stays locked while a job runs, and leaving a
     * server waits for the network, which may just then wait for that list.
     */
    public static void later(Runnable job) { later = job; }

    /** Menus get the mouse and the keyboard from the game's tick, which only runs while the clip moves. */
    public static void input() {
        Clips.frame();
        Runnable job = later;
        if (job != null) { later = null; job.run(); }
        Replay r = now;
        if (r == null || r.game.screen == null) return;
        r.game.screen.handleInputs();
        if (now == r && r.game.screen != null && !Film.runs()) r.game.screen.tick();
    }
}
