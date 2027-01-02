package gg.gore.client.mixin;

import gg.gore.client.hud.HudCache;
import gg.gore.client.hud.HudOverlay;
import gg.gore.client.studio.Crosshairs;
import gg.gore.client.studio.StudioConfig.Mod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GameGui;
import net.minecraft.client.gui.GuiElement;
import net.minecraft.client.render.TextRenderer;
import net.minecraft.client.render.Window;
import net.minecraft.client.render.platform.GlStateManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameGui.class)
abstract class GoreHudMixin extends GuiElement {
    @Shadow @Final private Minecraft minecraft;
    @Shadow public abstract TextRenderer getTextRenderer();
    @Shadow protected abstract boolean hasCrosshair();
    @Unique private final HudOverlay gore$overlay = new HudOverlay();

    @Inject(method = "render(F)V", at = @At("HEAD"), cancellable = true)
    private void gore$cached(float tickDelta, CallbackInfo callback) {
        if (HudCache.begin(minecraft)) {
            gore$overlay.renderLive(minecraft, getTextRenderer(), tickDelta);
            gg.gore.client.party.Pings.hud(minecraft, getTextRenderer());
            gore$crosshair();
            callback.cancel();
        }
    }

    @Redirect(method = "render(F)V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/gui/GameGui;hasCrosshair()Z"))
    private boolean gore$crosshairOutsideCache(GameGui gui) {
        return !HudCache.capturing() && !Mod.CROSSHAIR.enabled && hasCrosshair() && !gg.gore.client.clips.Replay.hides(gg.gore.client.clips.Project.CROSSHAIR);
    }

    @Inject(method = "render(F)V", at = @At("RETURN"))
    private void gore$draw(float tickDelta, CallbackInfo callback) {
        gore$overlay.render(minecraft, getTextRenderer());
        boolean cached = HudCache.capturing();
        if (cached) HudCache.end(minecraft);
        gore$overlay.renderLive(minecraft, getTextRenderer(), tickDelta);
        gg.gore.client.party.Pings.hud(minecraft, getTextRenderer());
        if (cached || Mod.CROSSHAIR.enabled) gore$crosshair();
    }

    @Unique
    private void gore$crosshair() {
        if (!hasCrosshair() || gg.gore.client.clips.Replay.hides(gg.gore.client.clips.Project.CROSSHAIR)) return;
        Window window = new Window(minecraft);
        if(Mod.CROSSHAIR.enabled) {
            Crosshairs.gameplay(minecraft,window.getWidth()/2,window.getHeight()/2);
            return;
        }
        minecraft.getTextureManager().bind(GuiElement.ICONS_LOCATION);
        GlStateManager.enableBlend();
        GlStateManager.blendFuncSeparate(775, 769, 1, 0);
        GlStateManager.enableAlphaTest();
        drawTexture(window.getWidth() / 2 - 7, window.getHeight() / 2 - 7, 0, 0, 16, 16);
        GlStateManager.blendFuncSeparate(770, 771, 1, 0);
    }
}
