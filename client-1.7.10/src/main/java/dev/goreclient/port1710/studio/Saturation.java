package dev.goreclient.port1710.studio;

import net.minecraft.client.Minecraft;
import net.minecraft.client.network.PlayerInfo;
import net.minecraft.entity.Entity;
import net.minecraft.entity.living.LivingEntity;
import net.minecraft.entity.living.effect.StatusEffect;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.server.entity.living.player.ServerPlayerEntity;

/**
 * The hidden part of the food bar. The server only sends it together with a new health or food level, so what the game knows gets
 * old while you run and jump. In your own world the real value is read. On a server it is the last value sent, less what the hunger
 * rules took since then where the server goes by them (see SaturationCount).
 */
public final class Saturation {
    private static final SaturationCount COUNT = new SaturationCount();
    private static PlayerEntity who;
    private static Object where;
    private static float real = -1;
    private static double x, z;
    private static LivingEntity target;
    private static int hurt, since;

    private Saturation() {}

    public static float level(Minecraft game) { return game.player == null ? 0 : real >= 0 ? real : guess(game.player); }

    /** What it should be by the rules, also in your own world. */
    public static float guess(PlayerEntity player) { return player == who ? COUNT.shown() : player.getHungerManager().getSaturationLevel(); }

    /** The real value in your own world, below zero elsewhere. */
    public static float real() { return real; }

    /** Whether this server was seen to go by the hunger rules. */
    public static boolean counting() { return COUNT.proven(); }

    /** The server's word: this is right at this moment. */
    public static void told(PlayerEntity player, float hearts, int level, float saturation) {
        // Moving to another game on a network is a new world, coming back to life is not.
        if (player.world != where) { where = player.world; COUNT.reset(); }
        if (player != who) { who = player; COUNT.reborn(); }
        COUNT.told(hearts, level, saturation, player.hasStatusEffect(StatusEffect.REGENERATION)
            || player.hasStatusEffect(StatusEffect.POISON) || player.hasStatusEffect(StatusEffect.WITHER) || player.isOnFire());
    }

    /** Running, jumping and swimming, as the game itself counts it. It adds .3 for every click on a player too, the server only for hits. */
    public static void tired(PlayerEntity player, float amount) {
        if (player == who && !player.abilities.invulnerable && amount != .3F) COUNT.tired(amount);
    }

    /** A click on somebody. It counts once they are seen to be hurt. */
    public static void attacked(PlayerEntity player, Entity entity) {
        if (player != who || !(entity instanceof LivingEntity)) return;
        if (entity != target) { target = (LivingEntity) entity; hurt = target.damagedTimer; }
        since = 0;
    }

    private static void hits(PlayerEntity player) {
        if (target == null) return;
        int left = target.damagedTimer;
        if (left > hurt && !player.abilities.invulnerable) COUNT.landed();
        hurt = left;
        if (++since > 40 || target.world != player.world) target = null;
    }

    /** A step has to reach the server and its answer has to come back. */
    private static int delay(Minecraft game, PlayerEntity player) {
        if (game.isIntegratedServerRunning() || game.getNetworkHandler() == null) return 0;
        String name = player.getGameProfile().getName();
        for (Object entry : game.getNetworkHandler().onlinePlayers)
            if (entry instanceof PlayerInfo && name.equals(((PlayerInfo) entry).name)) return ((PlayerInfo) entry).ping / 50 + 1;
        return 2;
    }

    public static void tick(Minecraft game) {
        PlayerEntity player = game.player;
        if (player == null) { who = null; where = null; target = null; COUNT.reset(); real = -1; return; }
        if (player == who) {
            double far = Math.max(Math.abs(player.x - x), Math.abs(player.z - z));
            if (far > 10) COUNT.doubt();   // nobody walks that far in one tick
            hits(player);
            COUNT.delay(delay(game, player));
            COUNT.tick();
        }
        x = player.x; z = player.z;
        real = own(game, player);
    }

    private static float own(Minecraft game, PlayerEntity player) {
        if (!game.isIntegratedServerRunning() || game.getServer() == null) return -1;
        try {
            ServerPlayerEntity same = game.getServer().getPlayerManager().get(player.getName());
            return same == null ? -1 : same.getHungerManager().getSaturationLevel();
        } catch (RuntimeException busy) {
            return real;   // the world's own thread is changing its list of players right now
        }
    }
}
