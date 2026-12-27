package dev.goreclient.port1710.mixin;

import net.minecraft.client.render.GameRenderer;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(GameRenderer.class)
public interface GameRendererTarget {
    @Accessor("targetEntity") void gore$target(Entity entity);
}
