package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.clips.Project;
import dev.goreclient.port1710.clips.Replay;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Names over heads can be left out of a clip. */
@Mixin(value = EntityRenderer.class, priority = 500)
abstract class ClipNamesMixin {
    @Inject(method = "renderNameTag(Lnet/minecraft/entity/Entity;Ljava/lang/String;DDDI)V", at = @At("HEAD"), cancellable = true, require = 1)
    private void gore$clipNames(Entity entity, String name, double x, double y, double z, int range, CallbackInfo ci) {
        if (Replay.hides(Project.NAMES)) ci.cancel();
    }
}
