package dev.goreclient.port1710.performance;

/** Counts the ticks of the client: how bright it is around an entity is looked up once in each. */
public final class EntityLight {
    public static final boolean ON = !Boolean.getBoolean("gore.performance.entityLight.forceOff");
    public static int tick = 1;

    private EntityLight() {}
}
