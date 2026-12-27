package dev.goreclient.port1710.gui;

/** One reusable axis of the HUD editor's drag guides, in Minecraft GUI pixels. */
final class HudSnap {
    /** How far a widget jumps to line up with the screen or a far widget, and with one right next to it. */
    static final int RADIUS = 4, NEAR = 6;
    /** The space left between two widgets that are put side by side. */
    static final int GAP = 2;
    /** Who the widget lines up with when it is not another widget. */
    static final int NOBODY = -1, SCREEN = -2;
    private int size, viewport, best;
    private boolean free;
    int position, guide, requested, peer;

    static int clamp(int start, int size, int viewport) {
        return Math.max(0, Math.min(start, viewport - size));
    }

    /** The empty space between two stretches, 0 when they touch or overlap. */
    static int apart(int start, int size, int other, int length) {
        return Math.max(0, Math.max(other - start - size, start - other - length));
    }

    void reset(int start, int size, int viewport, boolean free) {
        this.size = size;
        this.viewport = viewport;
        position = requested = clamp(start, size, viewport);
        guide = -1;
        peer = NOBODY;
        this.free = free || size <= 0 || size >= viewport;
        best = Integer.MAX_VALUE;
        align(0, viewport, SCREEN, false);
    }

    /** Lines up the edges and the middle. Equal distances keep the screen, then the first peer in stable widget order. */
    void align(int start, int length, int who, boolean near) {
        if (free || length <= 0 || length > viewport) return;
        int p = clamp(start, length, viewport), pull = near ? NEAR : RADIUS;
        offer(p, p, who, pull);
        offer(p + length - size, p + length - 1, who, pull);
        offer(p + length / 2 - size / 2, p + length / 2, who, pull);
    }

    /** Puts the widget right after or right before another one. There is no line for this, so guide stays -1. */
    void beside(int start, int length, int who) {
        if (free || length <= 0 || length > viewport) return;
        int p = clamp(start, length, viewport);
        offer(p + length + GAP, -1, who, NEAR);
        offer(p - GAP - size, -1, who, NEAR);
    }

    private void offer(int origin, int line, int who, int pull) {
        if (origin < 0 || origin > viewport - size) return;
        int distance = Math.abs(origin - requested), score = distance + NEAR - pull;
        if (distance <= pull && score < best) {
            best = score;
            position = origin;
            guide = line;
            peer = who;
        }
    }
}
