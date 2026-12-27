package gg.gore.client.mixin;

import gg.gore.client.performance.MultiplayerTerrain;
import net.minecraft.client.Minecraft;
import net.minecraft.client.world.ClientWorld;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Configure the active world's renderer before its first real column arrives. */
@Mixin(ClientWorld.class)
abstract class MultiplayerTerrainMixin {
    @Unique private boolean gore$trackerConfigured;

    @Inject(method = "updateChunk(IIZ)V", at = @At("HEAD"), require = 1, allow = 1)
    private void gore$allowSparseColumns(int x, int z, boolean load, CallbackInfo ci) {
        if (!load || gore$trackerConfigured) return;
        Minecraft game = Minecraft.getInstance();
        if (game == null || game.world != (Object) this) return;
        MultiplayerTerrain.configure(this, game.isIntegratedServerRunning());
        gore$trackerConfigured = true;
    }
}
