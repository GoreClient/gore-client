package dev.goreclient.port1710.mixin;

import net.minecraft.client.render.entity.EntityRenderDispatcher;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** For PlayerCrowd. */
@Mixin(EntityRenderDispatcher.class)
public interface EntityDispatcherAccess {
    @Invoker("renderHitbox") void gore1710$renderHitbox(Entity entity, double x, double y, double z, float yaw, float tickDelta);
}
