package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.hud.Reach;
import net.minecraft.client.Minecraft;
import net.minecraft.client.render.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
abstract class ReachMixin {
    @Inject(method = "pick(F)V", at = @At("RETURN"), require = 1)
    private void gore$picked(float part, CallbackInfo callback) { Reach.picked(Minecraft.getInstance(), part); }
}
