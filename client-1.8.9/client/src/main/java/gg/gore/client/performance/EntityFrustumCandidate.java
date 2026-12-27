package gg.gore.client.performance;

import gg.gore.client.mixin.EntityFrustumAccess;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.minecraft.client.render.Culler;
import net.minecraft.client.render.FrustumCuller;
import net.minecraft.client.render.FrustumData;
import net.minecraft.util.math.Box;

/** The original Culler call remains the fallback and the only path on unknown mod stacks. */
public final class EntityFrustumCandidate {
    private static final String KEY = "gore.performance.p04ExactFrustum";
    private static final boolean ENABLED = Boolean.getBoolean(KEY)
            && !Boolean.getBoolean(KEY + ".forceOff") && vanillaStack();

    private EntityFrustumCandidate() {}

    private static boolean vanillaStack() {
        try {
            List<String> ids = new ArrayList<>();
            for (ModContainer mod : FabricLoader.getInstance().getAllMods()) ids.add(mod.getMetadata().getId());
            return ExactFrustumKernel.knownVanillaStack(ids);
        } catch (RuntimeException | LinkageError unavailable) {
            return false;
        }
    }

    public static boolean visible(Culler original, Box box) {
        if (!ENABLED || original.getClass() != FrustumCuller.class || !(original instanceof EntityFrustumAccess)) {
            return original.isVisible(box);
        }
        EntityFrustumAccess access = (EntityFrustumAccess) original;
        return evaluate(original, box, access.gore$p04FrustumData(), access.gore$p04OffsetX(),
                access.gore$p04OffsetY(), access.gore$p04OffsetZ());
    }

    // No cached camera, shape or plane data. The mapped culler owns all fields.
    static boolean evaluate(Culler original, Box box, FrustumData data, double x, double y, double z) {
        int result = ExactFrustumKernel.test(data, x, y, z, box);
        return result == ExactFrustumKernel.FALLBACK ? original.isVisible(box) : result == ExactFrustumKernel.INSIDE;
    }
}
