package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.performance.RenderOptions;
import net.minecraft.block.AbstractLeavesBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

@Mixin(AbstractLeavesBlock.class)
abstract class FastLeavesMixin {
    @ModifyVariable(method="setCulling(Z)V",at=@At("HEAD"),argsOnly=true,require=1,allow=1)
    private boolean gore$fastLeaves(boolean fancy){return fancy&&!RenderOptions.Feature.LEAVES.enabled();}
}
