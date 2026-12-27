package gg.gore.client.mixin;

import net.minecraft.client.render.entity.EntityRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(EntityRenderer.class)
public interface EntityRendererAccess {
    @Accessor("shadowSize") float gore$shadowSize();
    @Accessor("shadowDarkness") float gore$shadowDarkness();
}
