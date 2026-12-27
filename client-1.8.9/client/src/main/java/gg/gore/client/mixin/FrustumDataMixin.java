package gg.gore.client.mixin;

import gg.gore.client.performance.ExactFrustumKernel;
import net.minecraft.client.render.FrustumData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** One corner per plane instead of eight, with vanilla's exact result. Off: -Dgore.performance.fastFrustum=false */
@Mixin(FrustumData.class)
abstract class FrustumDataMixin {
    @Unique private static final boolean gore$fast = !"false".equals(System.getProperty("gore.performance.fastFrustum"));
    @Shadow public float[][] frustum;

    @Inject(method = "contains(DDDDDD)Z", at = @At("HEAD"), cancellable = true)
    private void gore$oneCorner(double x0, double y0, double z0, double x1, double y1, double z1,
                                CallbackInfoReturnable<Boolean> result) {
        if (!gore$fast) return;
        int inside = ExactFrustumKernel.testRelative(frustum, x0, y0, z0, x1, y1, z1);
        if (inside != ExactFrustumKernel.FALLBACK) result.setReturnValue(inside == ExactFrustumKernel.INSIDE);
    }
}
