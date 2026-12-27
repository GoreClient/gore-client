package gg.gore.client.mixin;

import net.minecraft.client.render.entity.EntityRenderDispatcher;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(EntityRenderDispatcher.class)
public interface EntityDispatcherAccess {
    @Accessor("offsetX") double gore$offsetX();
    @Accessor("offsetY") double gore$offsetY();
    @Accessor("offsetZ") double gore$offsetZ();
    @Invoker("renderHitbox") void gore$renderHitbox(Entity entity, double x, double y, double z, float yaw, float tickDelta);
}
