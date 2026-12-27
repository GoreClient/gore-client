package dev.goreclient.port1710.performance;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import net.minecraft.entity.living.LivingEntity;
import net.minecraft.util.math.Box;

/**
 * Players that walls hide completely are not drawn, only their names. The renderer knows which pieces of ground can be
 * seen from where the camera is; when neither the piece a player stands in nor one two blocks around him is among them,
 * nothing of him can be seen. Asked every frame, so somebody who comes around a corner is there together with the ground
 * he stands on. He has to be hidden for a while before he is left out, counted from when he last came into view: what the
 * renderer knows can be a frame old, which would show at the edge of the screen while turning.
 */
public final class Walls {
    private static final long AFTER = 300_000_000L, GONE = 100_000_000L;
    private static final MethodHandle WALLED = Boolean.getBoolean("gore.performance.walls.forceOff") ? null : find();
    private static final boolean STATS = Boolean.getBoolean("gore.test.walls");
    private static int asked, left;
    /** Test only: gets everybody who is left out. */
    public static java.util.function.Consumer<LivingEntity> watcher;

    private Walls() {}

    private static MethodHandle find() {
        try {
            Class<?> d = double.class;
            return MethodHandles.publicLookup().findStatic(Class.forName("org.taumc.velox.ornithe.HiddenThings"), "walled", MethodType.methodType(boolean.class, d, d, d, d, d, d));
        } catch (ReflectiveOperationException | LinkageError absent) {
            return null;
        }
    }

    /** Only for a player the game wants to draw now. */
    static boolean hide(PlayerCrowd.Job j, LivingEntity p) {
        if (WALLED == null) return false;
        long now = System.nanoTime(), last = j.asked;
        j.asked = now;
        Box b = p.shape;
        boolean walled;
        try { walled = (boolean) WALLED.invokeExact(b.minX - 2, b.minY - 2, b.minZ - 2, b.maxX + 2, b.maxY + 2, b.maxZ + 2); }
        catch (Throwable failure) { return false; }
        if (!walled || last == 0 || now - last > GONE) j.open = now;
        boolean hide = walled && now - j.open > AFTER && p.vehicle == null && p.rider == null;
        if (STATS) {
            if (hide) {
                left++;
                if (watcher != null) watcher.accept(p);
            }
            if (++asked == 200000) {
                System.out.println("Gore walls: " + left + " of " + asked + " players left out");
                asked = left = 0;
            }
        }
        return hide;
    }
}
