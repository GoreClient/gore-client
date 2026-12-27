package dev.goreclient.port1710.mixin;

import net.minecraft.client.render.entity.EntityRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** For PlayerCrowd. */
@Mixin(EntityRenderer.class)
public interface EntityRendererAccess {
    @Accessor("shadowSize") float gore1710$shadowSize();
    @Accessor("shadowDarkness") float gore1710$shadowDarkness();
}
