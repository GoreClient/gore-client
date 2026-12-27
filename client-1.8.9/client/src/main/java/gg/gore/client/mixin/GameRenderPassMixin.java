package gg.gore.client.mixin;

import gg.gore.client.performance.BlockEntityVisibility;
import gg.gore.client.performance.FramePhaseDiagnostics;
import gg.gore.client.performance.FramePhaseDiagnostics.Phase;
import gg.gore.client.performance.RenderOptions;
import net.minecraft.client.render.Culler;
import net.minecraft.client.render.FrustumCuller;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.world.WorldRenderer;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
abstract class GameRenderPassMixin {
    @Redirect(method = "render(IFJ)V", at = @At(value = "INVOKE", target =
        "Lnet/minecraft/client/render/world/WorldRenderer;renderEntities(Lnet/minecraft/entity/Entity;Lnet/minecraft/client/render/Culler;F)V"))
    private void gore$withFrustum(WorldRenderer world, Entity camera, Culler culler, float tickDelta) {
        FramePhaseDiagnostics.begin(Phase.ENTITIES);
        try {
            if (!RenderOptions.Feature.BLOCK_ENTITIES.enabled() || !(culler instanceof FrustumCuller)) {
                world.renderEntities(camera, culler, tickDelta);
                return;
            }
            FrustumCuller previous = BlockEntityVisibility.setFrustum((FrustumCuller) culler);
            try {
                world.renderEntities(camera, culler, tickDelta);
            } finally {
                BlockEntityVisibility.setFrustum(previous);
            }
        } finally {
            FramePhaseDiagnostics.end(Phase.ENTITIES);
        }
    }

    @Inject(method = "render(FJ)V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/Mouse;tick()V"))
    private void gore$beginMouseUpdate(CallbackInfo callback) {
        FramePhaseDiagnostics.begin(Phase.MOUSE);
    }

    @Inject(method = "render(FJ)V", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
        target = "Lnet/minecraft/client/Mouse;tick()V"))
    private void gore$endMouseUpdate(CallbackInfo callback) {
        FramePhaseDiagnostics.end(Phase.MOUSE);
    }

    @Inject(method = "render(FJ)V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/gui/GameGui;render(F)V"))
    private void gore$beginHud(CallbackInfo callback) {
        FramePhaseDiagnostics.begin(Phase.HUD);
    }

    @Inject(method = "render(FJ)V", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
        target = "Lnet/minecraft/client/gui/GameGui;render(F)V"))
    private void gore$endHud(CallbackInfo callback) {
        FramePhaseDiagnostics.end(Phase.HUD);
    }

    @Inject(method = "updateLightMap(F)V", at = @At("HEAD"))
    private void gore$beginLightmap(CallbackInfo callback) {
        FramePhaseDiagnostics.begin(Phase.LIGHTMAP);
    }

    @Inject(method = "updateLightMap(F)V", at = @At("RETURN"))
    private void gore$endLightmap(CallbackInfo callback) {
        FramePhaseDiagnostics.end(Phase.LIGHTMAP);
    }

    @Inject(method = "render(IFJ)V", at = @At(value = "INVOKE", target =
        "Lnet/minecraft/client/render/world/WorldRenderer;setupRender(Lnet/minecraft/entity/Entity;DLnet/minecraft/client/render/Culler;IZ)V"))
    private void gore$beginTerrainSetup(CallbackInfo callback) {
        FramePhaseDiagnostics.begin(Phase.TERRAIN_SETUP);
    }

    @Inject(method = "render(IFJ)V", at = @At(value = "INVOKE", shift = At.Shift.AFTER, target =
        "Lnet/minecraft/client/render/world/WorldRenderer;setupRender(Lnet/minecraft/entity/Entity;DLnet/minecraft/client/render/Culler;IZ)V"))
    private void gore$endTerrainSetup(CallbackInfo callback) {
        FramePhaseDiagnostics.end(Phase.TERRAIN_SETUP);
    }

    @Inject(method = "render(IFJ)V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/render/world/WorldRenderer;compileChunksUntil(J)V"))
    private void gore$beginChunkPublication(CallbackInfo callback) {
        FramePhaseDiagnostics.begin(Phase.CHUNK_PUBLICATION);
    }

    @Inject(method = "render(IFJ)V", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
        target = "Lnet/minecraft/client/render/world/WorldRenderer;compileChunksUntil(J)V"))
    private void gore$endChunkPublication(CallbackInfo callback) {
        FramePhaseDiagnostics.end(Phase.CHUNK_PUBLICATION);
    }

    @Inject(method = "render(IFJ)V", at = @At(value = "INVOKE", target =
        "Lnet/minecraft/client/render/world/WorldRenderer;render(Lnet/minecraft/client/render/block/BlockLayer;DILnet/minecraft/entity/Entity;)I"))
    private void gore$beginTerrainDraw(CallbackInfo callback) {
        if (gg.gore.client.performance.PipelineTrial.PROFILE) gg.gore.client.performance.PipelineTrial.terrainStart();
        FramePhaseDiagnostics.begin(Phase.TERRAIN_DRAW);
    }

    @Inject(method = "render(IFJ)V", at = @At(value = "INVOKE", shift = At.Shift.AFTER, target =
        "Lnet/minecraft/client/render/world/WorldRenderer;render(Lnet/minecraft/client/render/block/BlockLayer;DILnet/minecraft/entity/Entity;)I"))
    private void gore$endTerrainDraw(CallbackInfo callback) {
        if (gg.gore.client.performance.PipelineTrial.PROFILE) gg.gore.client.performance.PipelineTrial.terrainEnd();
        FramePhaseDiagnostics.end(Phase.TERRAIN_DRAW);
    }

    @Inject(method = "render(IFJ)V", at = {
        @At(value = "INVOKE", target = "Lnet/minecraft/client/ParticleManager;renderLit(Lnet/minecraft/entity/Entity;F)V"),
        @At(value = "INVOKE", target = "Lnet/minecraft/client/ParticleManager;render(Lnet/minecraft/entity/Entity;F)V")
    })
    private void gore$beginParticles(CallbackInfo callback) {
        FramePhaseDiagnostics.begin(Phase.PARTICLES);
    }

    @Inject(method = "render(IFJ)V", at = {
        @At(value = "INVOKE", shift = At.Shift.AFTER,
            target = "Lnet/minecraft/client/ParticleManager;renderLit(Lnet/minecraft/entity/Entity;F)V"),
        @At(value = "INVOKE", shift = At.Shift.AFTER,
            target = "Lnet/minecraft/client/ParticleManager;render(Lnet/minecraft/entity/Entity;F)V")
    })
    private void gore$endParticles(CallbackInfo callback) {
        FramePhaseDiagnostics.end(Phase.PARTICLES);
    }

    @Inject(method = "render(IFJ)V", at = @At("HEAD"))
    private void gore$beginWorld(CallbackInfo callback) {
        if (gg.gore.client.performance.PipelineTrial.PROFILE) gg.gore.client.performance.PipelineTrial.worldStart();
        FramePhaseDiagnostics.begin(Phase.WORLD);
    }

    @Inject(method = "render(IFJ)V", at = @At("RETURN"))
    private void gore$endWorld(CallbackInfo callback) {
        if (gg.gore.client.performance.PipelineTrial.PROFILE) gg.gore.client.performance.PipelineTrial.worldEnd();
        FramePhaseDiagnostics.end(Phase.WORLD);
    }

    @Inject(method = "render(IFJ)V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/render/platform/GlStateManager;clear(I)V"))
    private void gore$beginClear(CallbackInfo callback) {
        FramePhaseDiagnostics.begin(Phase.CLEAR);
    }

    @Inject(method = "render(IFJ)V", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
        target = "Lnet/minecraft/client/render/platform/GlStateManager;clear(I)V"))
    private void gore$endClear(CallbackInfo callback) {
        FramePhaseDiagnostics.end(Phase.CLEAR);
    }
}
