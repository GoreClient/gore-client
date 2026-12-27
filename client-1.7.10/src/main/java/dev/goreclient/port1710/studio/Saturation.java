package dev.goreclient.port1710.studio;

import net.minecraft.client.Minecraft;
import net.minecraft.entity.living.effect.StatusEffect;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.server.entity.living.player.ServerPlayerEntity;

/**
 * The hidden part of the food bar. The server only sends it together with a new health or food level, so what the game knows gets
 * old while you run and jump. In your own world the real value is read. On a server the hunger rules of the game are followed from
 * the last value it sent, and every new value from the server puts it right again.
 */
public final class Saturation {
    private static PlayerEntity who;
    private static float shown, sent, spent, health, real = -1;
    private static int food, extra;
    private static boolean still;   // this server does not take saturation away

    private Saturation() {}

    public static float level(Minecraft game) { return game.player == null ? 0 : real >= 0 ? real : guess(game.player); }

    /** What it should be by the rules, also in your own world. */
    public static float guess(PlayerEntity player) { return player == who ? shown : player.getHungerManager().getSaturationLevel(); }

    /** The real value in your own world, below zero elsewhere. */
    public static float real() { return real; }

    /** The server's word: this is right at this moment. */
    public static void told(PlayerEntity player, float hearts, int level, float saturation) {
        if (player != who) { who = player; spent = 0; }
        else {
            boolean hurt = hearts < health, ate = level > food;
            if (hurt) spent += .3F;
            if (!ate) {
                if (saturation == sent && shown < sent - 1.5F) still = true;
                else if (saturation < sent) still = false;
                if (saturation < shown - .5F) spent = 0;                              // it was one step ahead of us
                else if (saturation > shown + .5F && saturation <= sent) spent = 3.9F; // we were ahead
            }
            if (spent > 4) spent = 4;   // whatever was due is in its number already
            // Healing from a full food bar costs food.
            if (!hurt && level >= 18 && hearts > health && hearts <= health + 1.01F && !player.hasStatusEffect(StatusEffect.REGENERATION)) spent += 3;
        }
        health = hearts; food = level; shown = sent = saturation; extra = 0;
    }

    /** Running, jumping, swimming and hitting, as the game itself counts it. */
    public static void tired(PlayerEntity player, float amount) {
        if (player == who && !still && !player.abilities.invulnerable) spent = Math.min(spent + amount, 40);
    }

    public static void tick(Minecraft game) {
        PlayerEntity player = game.player;
        if (player == null) { who = null; still = false; real = -1; return; }
        if (player == who && spent > 4) {
            spent -= 4;
            if (shown > 1) shown -= 1;
            // The server says so when it reaches zero. Silence means that it does not count.
            else if (shown > 0 && ++extra > 2) { still = true; spent = 0; shown = sent; }
        }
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
