package gg.gore.client.mixin;

import gg.gore.client.performance.EntityLight;
import net.minecraft.entity.Entity;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Several times a frame the same light is looked up; it only depends on where the entity was at the last tick. */
@Mixin(Entity.class)
abstract class EntityLightMixin {
    @Shadow public World world;
    @Shadow public double x;
    @Shadow public double y;
    @Shadow public double z;
    @Unique private int gore$levelTick, gore$level, gore$brightTick;
    @Unique private float gore$bright;
    @Unique private double gore$levelX, gore$levelY, gore$levelZ, gore$brightX, gore$brightY, gore$brightZ;

    @Inject(method = "getLightLevel(F)I", at = @At("HEAD"), cancellable = true, require = 1)
    private void gore$known(float delta, CallbackInfoReturnable<Integer> callback) {
        if (gore$levelTick == EntityLight.tick && gore$levelX == x && gore$levelY == y && gore$levelZ == z) callback.setReturnValue(gore$level);
    }

    @Inject(method = "getLightLevel(F)I", at = @At("RETURN"), require = 1)
    private void gore$keep(float delta, CallbackInfoReturnable<Integer> callback) {
        if (!EntityLight.ON || world == null || !world.isClient) return;
        gore$level = callback.getReturnValueI();
        gore$levelX = x;
        gore$levelY = y;
        gore$levelZ = z;
        gore$levelTick = EntityLight.tick;
    }

    @Inject(method = "getBrightness(F)F", at = @At("HEAD"), cancellable = true, require = 1)
    private void gore$knownBrightness(float delta, CallbackInfoReturnable<Float> callback) {
        if (gore$brightTick == EntityLight.tick && gore$brightX == x && gore$brightY == y && gore$brightZ == z) callback.setReturnValue(gore$bright);
    }

    @Inject(method = "getBrightness(F)F", at = @At("RETURN"), require = 1)
    private void gore$keepBrightness(float delta, CallbackInfoReturnable<Float> callback) {
        if (!EntityLight.ON || world == null || !world.isClient) return;
        gore$bright = callback.getReturnValueF();
        gore$brightX = x;
        gore$brightY = y;
        gore$brightZ = z;
        gore$brightTick = EntityLight.tick;
    }
}
