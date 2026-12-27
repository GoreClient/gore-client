package gg.gore.client.mixin;

import gg.gore.client.performance.RenderOptions;
import net.minecraft.client.render.block.BlockModelRenderer;
import net.minecraft.util.math.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(BlockModelRenderer.class)
abstract class BlockModelScratchMixin {
    @Unique private static final Direction[] GORE_MODEL_DIRECTIONS = Direction.values();

    // These methods only read the array's length or iterate over its entries.
    @Redirect(method = {"tesselateWithAmbientOcclusion", "computeFaceShape"}, at = @At(value = "INVOKE",
        target = "Lnet/minecraft/util/math/Direction;values()[Lnet/minecraft/util/math/Direction;"))
    private Direction[] gore$reuseDirections() {
        return RenderOptions.Feature.MODEL_SCRATCH.enabled() ? GORE_MODEL_DIRECTIONS : Direction.values();
    }
}
