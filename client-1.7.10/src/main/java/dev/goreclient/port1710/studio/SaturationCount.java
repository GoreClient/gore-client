package dev.goreclient.port1710.studio;

/**
 * Follows the saturation a server keeps to itself. The server's last word is what is shown. The hunger rules are followed in the
 * background, and are only shown once a value from the server proves that it goes by them: lobbies and many minigames do not.
 *
 * Every 4 points of effort cost 1 saturation. How far the server is towards the next one is never sent, so the least and the most it
 * can be are kept. The number only goes down when even the least is enough, so the server does not have to put it back up. Should it
 * still be a moment early, the lower number stays for up to HOLD ticks: the server is about to get there.
 */
final class SaturationCount {
    private static final float STEP = 4;
    private static final int HOLD = 100;
    private final float[] late = new float[32];   // effort of the last ticks that the server's answer cannot hold yet
    private float ours, sent, health, least, most = STEP, trust = 1, early;
    private int food, silent, steps, now, delay, healed, hold;
    private boolean proven;

    /** Another world or server: nothing is known about how it counts. */
    void reset() { proven = false; trust = 1; unknown(); }

    /** The same place with a new body. */
    void reborn() { unknown(); health = 0; food = 20; ours = sent = 0; }

    /** Sent somewhere else in the same world, back to the lobby after a fight for example: the server has to prove itself again. */
    void doubt() { proven = false; }

    private void unknown() { least = 0; most = STEP; silent = steps = hold = 0; java.util.Arrays.fill(late, 0); }

    float shown() { return !proven ? sent : hold > 0 ? Math.min(ours, early) : ours; }
    boolean proven() { return proven; }

    /** How many ticks pass before the server's answer to a step arrives. */
    void delay(int ticks) { delay = Math.max(0, Math.min(ticks, late.length - 1)); }

    /** The server's word: this is right at this moment. Unsure: fire, poison and the like hurt or heal for free. */
    void told(float hearts, int level, float saturation, boolean unsure) {
        boolean hurt = hearts < health, ate = level > food;
        float before = shown();
        boolean soon = !ate && (steps > 0 || hold > 0) && saturation <= sent + .01F && saturation > before + .01F && saturation <= before + 1.01F;
        if (ate) { least = 0; most = STEP; }                       // it may have gone down before it went up
        else if (saturation > sent + .5F) { proven = false; least = 0; most = STEP; }   // filled up without food: a new round, or the end of one
        else {
            float paid = STEP * (float) Math.ceil(sent - saturation - .01F), low = least + STEP * steps - paid, high = most + STEP * steps - paid;
            if (paid > 0 && high >= 0 && high + paid > STEP + .5F) proven = true;
            else if (paid == 0 && low > 2 * STEP) proven = false;
            boolean ahead = low > STEP;
            trust = ahead ? trust * .5F : Math.min(1, trust + (high < 0 ? .2F : .005F));   // ahead: this server asks less than we thought
            least = ahead || high < 0 ? 0 : Math.max(low, 0);
            most = high < 0 ? STEP : Math.min(high, STEP);
        }
        if (hurt) spend(unsure ? 0 : .3F, .3F);
        // Healing from a full food bar costs food: one point of health every 4 seconds. A potion heals for free.
        float up = hearts - health;
        if (level >= 18 && up > 0 && up <= 1.01F) {
            boolean natural = up > .99F && healed > 70 && !unsure;
            spend(natural ? 3 : 0, 3);
            if (natural) healed = 0;
        }
        if (!soon) hold = 0;
        else if (hold == 0) { hold = HOLD; early = before; }
        health = hearts; food = level; ours = sent = saturation; silent = steps = 0;
    }

    /** Running, jumping and swimming. */
    void tired(float amount) { late[now] += amount; }

    /** One of our hits did damage. The server has said so, so it has counted it already. */
    void landed() { spend(.3F, .3F); }

    private void spend(float sure, float maybe) { least = Math.min(least + sure * .92F * trust, 60); most = Math.min(most + maybe * 1.05F, 100); }

    void tick() {
        int then = (now - delay + late.length) % late.length;
        float amount = late[then];
        late[then] = 0;
        // A shorter delay must not leave anything behind.
        for (int i = delay + 1; i < late.length; i++) { int old = (now - i + late.length) % late.length; amount += late[old]; late[old] = 0; }
        now = (now + 1) % late.length;
        healed++;
        if (hold > 0) hold--;
        spend(amount, amount);
        if (least <= STEP) return;
        // The server says so when it reaches zero. Silence means that it does not count.
        if (ours > 1) ours -= 1;
        else if (ours > 0) { if (++silent > 2) { proven = false; unknown(); ours = sent; return; } }
        else { least = 0; return; }
        least -= STEP; most = Math.max(most - STEP, least); steps++;
    }
}
