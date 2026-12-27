package gg.gore.client.mixin;

import gg.gore.client.performance.InsetSmoothLighting;
import gg.gore.client.performance.GraphicsStartup;
import java.util.BitSet;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.WorldView;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Experimental Max mode. Preserve vanilla corner gathering and packed sky/block channels. */
@Mixin(targets = "net.minecraft.client.render.block.BlockModelRenderer$AmbientOcclusionFace")
abstract class InsetSmoothLightingMixin {
    @Unique private static final boolean gore$ENHANCED = GraphicsStartup.requested(GraphicsStartup.ENHANCED_AO);

    @Shadow @Final private float[] brightness;
    @Shadow @Final private int[] lightMap;

    @Shadow public abstract void compute(WorldView world, Block block, BlockPos pos, Direction direction,
            float[] shape, BitSet flags);

    @Inject(method = "compute(Lnet/minecraft/world/WorldView;Lnet/minecraft/block/Block;Lnet/minecraft/util/math/BlockPos;Lnet/minecraft/util/math/Direction;[FLjava/util/BitSet;)V",
        at = @At("RETURN"), require = 1, allow = 1)
    private void gore$blendInset(WorldView world, Block block, BlockPos pos, Direction direction,
            float[] shape, BitSet flags, CallbackInfo ci) {
        // Bit 0 already asks vanilla to sample the adjacent layer. It also guards reentry.
        if (!gore$ENHANCED || flags.get(0) || Minecraft.getInstance().options.ambientOcclusion != 2) return;
        float weight = InsetSmoothLighting.adjacentWeight(shape, direction.getId());
        if (weight == 0f) return;

        float b0 = brightness[0], b1 = brightness[1], b2 = brightness[2], b3 = brightness[3];
        int l0 = lightMap[0], l1 = lightMap[1], l2 = lightMap[2], l3 = lightMap[3];
        flags.set(0);
        try {
            compute(world, block, pos, direction, shape, flags);
        } finally {
            flags.clear(0);
        }
        brightness[0] = InsetSmoothLighting.blend(b0, brightness[0], weight);
        brightness[1] = InsetSmoothLighting.blend(b1, brightness[1], weight);
        brightness[2] = InsetSmoothLighting.blend(b2, brightness[2], weight);
        brightness[3] = InsetSmoothLighting.blend(b3, brightness[3], weight);
        lightMap[0] = InsetSmoothLighting.blendLight(l0, lightMap[0], weight);
        lightMap[1] = InsetSmoothLighting.blendLight(l1, lightMap[1], weight);
        lightMap[2] = InsetSmoothLighting.blendLight(l2, lightMap[2], weight);
        lightMap[3] = InsetSmoothLighting.blendLight(l3, lightMap[3], weight);
    }
}
