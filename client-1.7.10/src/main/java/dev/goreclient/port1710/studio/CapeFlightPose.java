package dev.goreclient.port1710.studio;

import java.lang.ref.WeakReference;

/** Visual-only limits for the local player's 1.7.10 flight cape. */
public final class CapeFlightPose {
    private static final double BLEND_TICKS = 3.0;
    private WeakReference<Object> player;
    private WeakReference<Object> level;
    private double lastFrame;
    private double transitionStart;
    private float startWeight;
    private boolean towardFlight;

    public float weight(Object owner, Object world, int tick, float partial, boolean flying) {
        if (!Float.isFinite(partial)) return flying ? 1f : 0f;
        double now = tick + (double) Math.max(0f, Math.min(1f, partial));
        if (player == null || player.get() != owner || level.get() != world
                || now < lastFrame || now - lastFrame > 2 * BLEND_TICKS) {
            player = new WeakReference<>(owner);
            level = new WeakReference<>(world);
            towardFlight = flying;
            startWeight = flying ? 1f : 0f;
            transitionStart = lastFrame = now;
            return startWeight;
        }
        lastFrame = now;
        float weight = sample(now);
        if (flying != towardFlight) {
            transitionStart = now;
            startWeight = weight;
            towardFlight = flying;
        }
        return weight;
    }

    private float sample(double now) {
        double t = (now - transitionStart) / BLEND_TICKS;
        if (t >= 1.0) return towardFlight ? 1f : 0f;
        t = t * t * (3.0 - 2.0 * t);
        return startWeight + (float)(t * ((towardFlight ? 1f : 0f) - startWeight));
    }

    public static float pitch(float ordinary, float unclamped, float neutral, float weight) {
        if (weight <= 0f || !Float.isFinite(unclamped)) return ordinary;
        float delta = unclamped - neutral;
        // Keep small motions and the chosen base tilt. Compress extreme lag
        // continuously so sprint flight cannot pin the cape past horizontal.
        float bounded = delta >= 0
                ? neutral + softLimit(delta, 80f - neutral, 12f)
                : neutral - softLimit(-delta, neutral, 4f);
        return mix(ordinary, bounded, weight);
    }

    public static float sway(float ordinary, float weight) {
        if (weight <= 0f || !Float.isFinite(ordinary)) return ordinary;
        float bounded = Math.copySign(softLimit(Math.abs(ordinary), 24f, 7f), ordinary);
        return mix(ordinary, bounded, weight);
    }

    private static float softLimit(float value, float ceiling, float knee) {
        if (ceiling <= 0f) return 0f;
        knee = Math.min(knee, ceiling * .5f);
        if (value <= knee) return value;
        float span = ceiling - knee;
        // Quotient form stays finite even for non-game-sized float inputs.
        return knee + span * (1f - span / (span + value - knee));
    }

    private static float mix(float ordinary, float bounded, float weight) {
        if (weight >= 1f || ordinary == bounded) return bounded;
        return ordinary + weight * (bounded - ordinary);
    }
}
