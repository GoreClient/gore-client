package gg.gore.client.mixin;

import gg.gore.client.performance.PipelineTrial;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GameGui;
import net.minecraft.client.render.Window;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.client.render.platform.Lighting;
import net.minecraft.entity.Entity;
import net.minecraft.entity.living.player.PlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameGui.class)
abstract class EmptyHotbarMixin {
    @Shadow private Minecraft minecraft;
    @Unique private static final boolean gore$emptyHotbarTrial = Boolean.getBoolean("gore.trial.emptyHotbar");

    @Inject(method = "renderHotbar", at = @At(value = "INVOKE", target =
        "Lnet/minecraft/client/render/platform/GlStateManager;enableRescaleNormal()V"), cancellable = true)
    private void gore$skipEmptyItemPass(Window window, float delta, CallbackInfo callback) {
        if (!gg.gore.client.performance.RenderOptions.Feature.EMPTY_HOTBAR.enabled()
            && (!gore$emptyHotbarTrial || (PipelineTrial.mode & 8) == 0)) return;
        Entity view = minecraft.getCamera();
        if (!(view instanceof PlayerEntity)) return;
        PlayerEntity player = (PlayerEntity) view;
        for (int slot = 0; slot < 9; slot++) {
            if (player.inventory.getItem(slot) != null) return;
        }
        // The background and selected-slot outline were drawn above. Leave the same GL state as the normal tail.
        Lighting.turnOff();
        GlStateManager.blendFuncSeparate(770, 771, 1, 0);
        GlStateManager.disableRescaleNormal();
        GlStateManager.disableBlend();
        callback.cancel();
    }
}
