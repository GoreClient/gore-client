package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.performance.EntityLight;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class EntityLightTickMixin {
    @Inject(method = "tick()V", at = {@At("HEAD"), @At("RETURN")}, require = 2)
    private void gore$tick(CallbackInfo callback) { EntityLight.tick++; }
}
