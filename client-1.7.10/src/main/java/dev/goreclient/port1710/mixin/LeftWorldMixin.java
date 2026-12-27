package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.studio.SneakEase;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleManager;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.block.entity.BlockEntityRenderDispatcher;
import net.minecraft.client.render.entity.EntityRenderDispatcher;
import net.minecraft.client.render.world.WorldRenderer;
import net.minecraft.client.world.ClientWorld;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Vanilla keeps the last world, its players and all its terrain in memory on the title screen until the next join. This
 * puts the same empty values back that the game starts with. -Dgore.performance.keepLeftWorld=true turns it off.
 */
@Mixin(Minecraft.class)
abstract class LeftWorldMixin {
    @Shadow public WorldRenderer worldRenderer;
    @Shadow public ParticleManager particleManager;
    @Shadow public GameRenderer gameRenderer;

    @Inject(method = "setWorld(Lnet/minecraft/client/world/ClientWorld;Ljava/lang/String;)V", at = @At("TAIL"), require = 1)
    private void gore$forgetWorld(ClientWorld world, String message, CallbackInfo ci) {
        if (world != null || Boolean.getBoolean("gore.performance.keepLeftWorld")) return;
        Minecraft game = (Minecraft) (Object) this;
        if (worldRenderer != null) worldRenderer.setWorld(null);
        if (particleManager != null) particleManager.setWorld(null);
        EntityRenderDispatcher entities = EntityRenderDispatcher.INSTANCE;
        if (entities != null) {
            entities.setWorld(null);
            entities.camera = null;
            entities.targetEntity = null;
        }
        BlockEntityRenderDispatcher.INSTANCE.setWorld(null);
        BlockEntityRenderDispatcher.INSTANCE.camera = null;
        if (gameRenderer != null) ((GameRendererTarget) gameRenderer).gore$target(null);
        game.targetEntity = null;
        game.crosshairTarget = null;
        SneakEase.tick(null);
    }
}
