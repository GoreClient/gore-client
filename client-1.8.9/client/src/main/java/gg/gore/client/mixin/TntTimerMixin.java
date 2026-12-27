package gg.gore.client.mixin;

import gg.gore.client.studio.StudioConfig.Mod;
import gg.gore.client.studio.TntTimer;
import net.minecraft.client.render.entity.EntityRenderDispatcher;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.client.render.entity.PrimedTntRenderer;
import net.minecraft.entity.PrimedTntEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PrimedTntRenderer.class)
abstract class TntTimerMixin extends EntityRenderer<PrimedTntEntity> {
    private TntTimerMixin(EntityRenderDispatcher dispatcher) { super(dispatcher); }

    @Inject(method = "render(Lnet/minecraft/entity/PrimedTntEntity;DDDFF)V", at = @At("TAIL"), require = 1, allow = 1)
    private void gore$timer(PrimedTntEntity tnt, double x, double y, double z, float turn, float delta, CallbackInfo ci) {
        if (Mod.TNT_TIMER.enabled) TntTimer.add(dispatcher.cameraYaw, dispatcher.cameraPitch, tnt, x, y, z, delta);
    }
}
