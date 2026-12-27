package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.studio.StudioConfig.Mod;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

import net.minecraft.client.gui.GameGui;

@Mixin(GameGui.class)
abstract class OverlayChoices {
    @Inject(method="renderPumpkinOverlay(II)V",at=@At("HEAD"),cancellable=true,require=1,allow=1)
    private void gore1710$pumpkin(CallbackInfo ci) {
        if(Mod.OVERLAYS.enabled && Mod.OVERLAYS.get(6)==0) ci.cancel();
    }

    @Inject(method="renderPortalOverlay(FII)V",at=@At("HEAD"),cancellable=true,require=1,allow=1)
    private void gore1710$portal(CallbackInfo ci) {
        if(Mod.OVERLAYS.enabled && Mod.OVERLAYS.get(7)==0) ci.cancel();
    }

    // Only this HUD branch changes; vanilla still owns blend, depth and smoothing.
    @Redirect(method="render(FZII)V",at=@At(value="INVOKE",
        target="Lnet/minecraft/client/Minecraft;isFancyGraphicsEnabled()Z"),require=1,allow=1)
    private boolean gore1710$showVignette() {
        return Mod.VIGNETTE.enabled;
    }

    @ModifyArg(method="render(FZII)V",at=@At(value="INVOKE",
        target="Lnet/minecraft/client/gui/GameGui;renderVignette(FII)V"),index=0,require=1,allow=1)
    private float gore1710$vignetteLight(float brightness) {
        // Vanilla converts brightness to darkness (1 - brightness) and smooths it.
        return Math.min(brightness,1.0F-Mod.VIGNETTE.get(0)*0.01F);
    }
}
