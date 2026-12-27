package gg.gore.client.mixin;

import gg.gore.client.studio.StudioVisuals;
import net.minecraft.client.render.entity.ItemRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(ItemRenderer.class)
abstract class StudioItemGlintMixin {
    @ModifyArg(method = "renderEnchantmentGlint(Lnet/minecraft/client/resource/model/BakedModel;)V",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/entity/ItemRenderer;render(Lnet/minecraft/client/resource/model/BakedModel;I)V", ordinal = 0),
        index = 1, require = 1, allow = 1)
    private int gore$firstGlint(int vanilla) {
        return StudioVisuals.itemGlint(vanilla, false);
    }

    @ModifyArg(method = "renderEnchantmentGlint(Lnet/minecraft/client/resource/model/BakedModel;)V",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/entity/ItemRenderer;render(Lnet/minecraft/client/resource/model/BakedModel;I)V", ordinal = 1),
        index = 1, require = 1, allow = 1)
    private int gore$secondGlint(int vanilla) {
        return StudioVisuals.itemGlint(vanilla, true);
    }
}
