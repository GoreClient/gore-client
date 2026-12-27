package gg.gore.client.mixin;

import gg.gore.client.studio.WaypointRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.render.GameRenderer;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
abstract class StudioWaypointRenderMixin {
    @Shadow private Minecraft minecraft;

    // Last unconditional gate before vanilla clears scene depth for the hand.
    // Runs once per world view (per eye for stereo), independent of HUD caching.
    @Inject(method = "render(IFJ)V", at = @At(value = "FIELD", opcode = Opcodes.GETFIELD,
            target = "Lnet/minecraft/client/render/GameRenderer;newCamPitch:Z"))
    private void gore$waypoints(int pass, float tickDelta, long deadline, CallbackInfo ci) {
        gg.gore.client.studio.TntTimer.frame(minecraft);
        gg.gore.client.studio.BarrierOutlines.render(minecraft, tickDelta);
        WaypointRenderer.render(minecraft, tickDelta);
        gg.gore.client.party.PartyMarkers.render(minecraft, tickDelta);
    }
}
