package gg.gore.client.performance;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Collection;
import java.util.Map;
import net.minecraft.client.render.block.BlockLayer;
import net.minecraft.client.render.world.WorldRenderer;

/** Checks the active Celeritas render-pass mapping before removing any vanilla layer calls. */
public final class CeleritasPasses {
    private static final Class<?> EXTENSION;
    private static final MethodHandle WORLD_RENDERER;
    private static final MethodHandle CONFIGURATION;
    private static final MethodHandle VANILLA_STAGES;

    static {
        Class<?> extension = null;
        MethodHandle renderer = null;
        MethodHandle config = null;
        MethodHandle stages = null;
        try {
            MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            extension = Class.forName("org.taumc.celeritas.impl.extensions.RenderGlobalExtension", false,
                CeleritasPasses.class.getClassLoader());
            Class<?> worldRenderer = extension.getMethod("sodium$getWorldRenderer").getReturnType();
            Class<?> passConfig = worldRenderer.getMethod("getRenderPassConfiguration").getReturnType();
            renderer = lookup.findVirtual(extension, "sodium$getWorldRenderer", MethodType.methodType(worldRenderer))
                .asType(MethodType.methodType(Object.class, Object.class));
            config = lookup.findVirtual(worldRenderer, "getRenderPassConfiguration", MethodType.methodType(passConfig))
                .asType(MethodType.methodType(Object.class, Object.class));
            stages = lookup.unreflect(passConfig.getMethod("vanillaRenderStages"))
                .asType(MethodType.methodType(Map.class, Object.class));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            // All other renderers continue to receive their normal layer calls.
        }
        EXTENSION = extension;
        WORLD_RENDERER = renderer;
        CONFIGURATION = config;
        VANILLA_STAGES = stages;
    }

    private CeleritasPasses() {}

    public static boolean hasCombinedCutout(WorldRenderer worldRenderer) {
        if (VANILLA_STAGES == null || !EXTENSION.isInstance(worldRenderer)) return false;
        try {
            Object renderer = (Object) WORLD_RENDERER.invokeExact((Object) worldRenderer);
            if (renderer == null) return false;
            Object config = (Object) CONFIGURATION.invokeExact(renderer);
            if (config == null) return false;
            Map<?, ?> stages = (Map<?, ?>) VANILLA_STAGES.invokeExact(config);
            return !empty(stages.get(BlockLayer.SOLID)) && empty(stages.get(BlockLayer.CUTOUT_MIPPED))
                && empty(stages.get(BlockLayer.CUTOUT));
        } catch (Throwable unavailable) {
            if (unavailable instanceof VirtualMachineError) throw (VirtualMachineError) unavailable;
            return false;
        }
    }

    private static boolean empty(Object passes) {
        return passes == null || (passes instanceof Collection && ((Collection<?>) passes).isEmpty());
    }
}
