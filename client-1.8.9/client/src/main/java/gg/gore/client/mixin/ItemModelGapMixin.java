package gg.gore.client.mixin;

import gg.gore.client.studio.ItemEdges;
import java.util.List;
import net.minecraft.client.render.model.block.BlockElement;
import net.minecraft.client.render.model.block.ItemModelGenerator;
import net.minecraft.client.render.texture.TextureAtlasSprite;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Fixes the pinholes in flat items: see {@link ItemEdges}. Only runs while item models are being loaded. */
@Mixin(ItemModelGenerator.class)
abstract class ItemModelGapMixin {
    @Inject(method = "addSideElements", at = @At("HEAD"), cancellable = true)
    private void gore$closedEdges(TextureAtlasSprite sprite, String texture, int tint, CallbackInfoReturnable<List<BlockElement>> callback) {
        int[][] frames = new int[sprite.getFrameCount()][];
        for (int i = 0; i < frames.length; i++) frames[i] = sprite.getFrame(i)[0];
        callback.setReturnValue(ItemEdges.build(frames, sprite.getWidth(), sprite.getHeight(), texture, tint));
    }
}
