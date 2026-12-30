package dev.goreclient.port1710.studio;

/**
 * Follows the saturation a server keeps to itself. The server's last word is what is shown. The hunger rules are followed in the
 * background, and are only shown once a value from the server proves that it goes by them: lobbies and many minigames do not.
 */
final class SaturationCount {
    private float ours, sent, spent, health;
    private int food, silent;
    private boolean proven;

    /** Another world or server: nothing is known about how it counts. */
    void reset() { proven = false; spent = 0; silent = 0; }

    /** The same place with a new body. */
    void reborn() { spent = 0; silent = 0; health = 0; food = 20; ours = sent = 0; }

    /** Sent somewhere else in the same world, back to the lobby after a fight for example: the server has to prove itself again. */
    void doubt() { proven = false; }

    float shown() { return proven ? ours : sent; }
    boolean proven() { return proven; }

    /** The server's word: this is right at this moment. */
    void told(float hearts, int level, float saturation, boolean regenerating) {
        boolean hurt = hearts < health, ate = level > food;
        if (hurt) spent += .3F;
        if (!ate) {
            if (saturation < sent && ours < sent - .5F && Math.abs(saturation - ours) <= 1.5F) proven = true;
            else if (saturation >= sent && ours < sent - 1.5F) proven = false;
            else if (saturation > sent + .5F) proven = false;                    // filled up without food: a new round, or the end of one
            if (saturation < ours - .5F) spent = 0;                              // it was one step ahead of us
            else if (saturation > ours + .5F && saturation <= sent) spent = 3.9F; // we were ahead
        }
        if (spent > 4) spent = 4;   // whatever was due is in its number already
        // Healing from a full food bar costs food.
        if (!hurt && level >= 18 && hearts > health && hearts <= health + 1.01F && !regenerating) spent += 3;
        health = hearts; food = level; ours = sent = saturation; silent = 0;
    }

    void tired(float amount) { spent = Math.min(spent + amount, 40); }

    void tick() {
        if (spent <= 4) return;
        spent -= 4;
        if (ours > 1) ours -= 1;
        // The server says so when it reaches zero. Silence means that it does not count.
        else if (ours > 0 && ++silent > 2) { proven = false; spent = 0; silent = 0; ours = sent; }
    }
}
