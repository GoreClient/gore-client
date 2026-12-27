package gg.gore.client.mixin;

import java.util.List;
import net.minecraft.client.render.entity.LivingEntityRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(LivingEntityRenderer.class)
public interface LivingRendererAccess {
    @Accessor("layers") List gore$layers();
}
