package dev.goreclient.port1710.performance;

import dev.goreclient.port1710.studio.StudioConfig.Mod;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import net.minecraft.client.Minecraft;

/** Glass that is not drawn. The renderer leaves it out while it builds chunks, so it costs nothing and even saves a little. */
public final class ClearGlass {
    private static final int BLOCKS = 1, PANES = 2, STAINED = 4;
    private static final MethodHandle HIDE = find();
    private static int told;

    private ClearGlass() {}

    private static MethodHandle find() {
        try {
            return MethodHandles.publicLookup().findStatic(Class.forName("org.taumc.velox.ornithe.ClearGlass"), "hide", MethodType.methodType(void.class, int.class));
        } catch (ReflectiveOperationException | LinkageError absent) {
            return null;
        }
    }

    public static boolean offered() { return HIDE != null; }

    /** Every tick: passes on what is picked, and has the chunks built again when it is something new. */
    public static void tick(Minecraft game) {
        Mod mod = Mod.CLEAR_GLASS;
        int kinds = mod.enabled ? (mod.get(0) != 0 ? BLOCKS : 0) | (mod.get(1) != 0 ? PANES : 0) | (mod.get(2) != 0 ? STAINED : 0) : 0;
        if ((kinds & (BLOCKS | PANES)) == 0) kinds = 0;
        if (kinds == told || HIDE == null) return;
        told = kinds;
        try { HIDE.invokeExact(kinds); } catch (Throwable failure) { throw new IllegalStateException(failure); }
        if (game.world != null) game.worldRenderer.reload();
    }
}
