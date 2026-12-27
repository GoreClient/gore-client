package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.studio.StudioConfig.Mod;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

import dev.goreclient.port1710.studio.StudioVisuals;
import net.minecraft.client.render.world.WorldRenderer;
import net.minecraft.util.math.Box;

@Mixin(WorldRenderer.class)
abstract class OutlineStyle {
    @Redirect(method="renderBlockOutline(Lnet/minecraft/entity/living/player/PlayerEntity;Lnet/minecraft/world/HitResult;IF)V",
            at=@At(value="INVOKE",target="Lnet/minecraft/client/render/world/WorldRenderer;renderOutline(Lnet/minecraft/util/math/Box;I)V"),
            require=1,allow=1)
    private void gore1710$highlight(Box selection,int vanilla){
        StudioVisuals.highlight(selection,vanilla);
    }
}
