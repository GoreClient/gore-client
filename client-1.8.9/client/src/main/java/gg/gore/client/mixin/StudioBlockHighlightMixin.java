package gg.gore.client.mixin;

import gg.gore.client.studio.StudioVisuals;
import net.minecraft.client.render.world.WorldRenderer;
import net.minecraft.util.math.Box;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(WorldRenderer.class)
abstract class StudioBlockHighlightMixin {
    @Redirect(method = "renderBlockOutline(Lnet/minecraft/entity/living/player/PlayerEntity;Lnet/minecraft/world/HitResult;IF)V",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/world/WorldRenderer;renderOutlineShape(Lnet/minecraft/util/math/Box;)V"),
        require = 1, allow = 1)
    private void gore$highlightSelection(Box box) {
        StudioVisuals.highlight(box);
    }
}
