package dev.goreclient.port1710.performance;

import java.io.IOException;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/** How much tall grass and fern is drawn, all of it unless the player picks less. The renderer leaves it out while it builds chunks. */
public final class GrassAmount {
    public static final String[] NAMES = {"All", "Half", "None"};
    private static final int[] PERCENT = {100, 50, 0};
    private static final MethodHandle KEEP = find();

    private GrassAmount() {}

    private static MethodHandle find() {
        try {
            return MethodHandles.publicLookup().findStatic(Class.forName("org.taumc.velox.ornithe.ThinGrass"), "keep", MethodType.methodType(void.class, int.class));
        } catch (ReflectiveOperationException | LinkageError absent) {
            return null;
        }
    }

    public static boolean offered() { return KEEP != null; }

    public static int picked() {
        int percent = RenderOptions.tallGrass();
        for (int i = 0; i < PERCENT.length; i++) if (PERCENT[i] == percent) return i;
        return 0;
    }

    public static void pick(int index) throws IOException {
        if (index != picked()) RenderOptions.tallGrass(PERCENT[index]);
    }

    static void tell(int percent) {
        if (KEEP == null) return;
        try { KEEP.invokeExact(percent); } catch (Throwable failure) { throw new IllegalStateException(failure); }
    }
}
