package gg.gore.client.mixin;

import gg.gore.client.performance.RenderOptions;
import net.minecraft.block.AbstractLeavesBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(AbstractLeavesBlock.class)
abstract class MaxFpsLeavesMixin {
    @ModifyVariable(method = "setCulling(Z)V", at = @At("HEAD"), argsOnly = true)
    private boolean gore$fastLeaves(boolean fancy) {
        return fancy && !RenderOptions.Feature.LEAVES.enabled();
    }
}
