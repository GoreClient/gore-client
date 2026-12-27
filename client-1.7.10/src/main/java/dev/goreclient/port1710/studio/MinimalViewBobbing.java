package dev.goreclient.port1710.studio;

/** Optional render setting attached to the active GameOptions instance by its mixin. */
public interface MinimalViewBobbing {
    boolean gore$minimalViewBobbing();

    static float amplitude(float vanilla, boolean minimal) {
        return minimal ? vanilla * .25f : vanilla;
    }
}
