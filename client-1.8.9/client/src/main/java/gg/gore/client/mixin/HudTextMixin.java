package gg.gore.client.mixin;

import gg.gore.client.hud.HudTextBatch;
import gg.gore.client.performance.TextLines;
import gg.gore.client.performance.p05.AsciiWidthOwner;
import org.spongepowered.asm.mixin.injection.Redirect;
import net.minecraft.client.render.TextRenderer;
import net.minecraft.client.render.texture.TextureManager;
import net.minecraft.resource.Identifier;
import net.minecraft.client.resource.manager.ResourceManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import net.minecraft.client.render.platform.GlStateManager;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(TextRenderer.class)
abstract class HudTextMixin {
    @Shadow private int[] characterWidths;
    @Shadow @Final private Identifier fontLocation;
    @Shadow @Final private TextureManager textureManager;
    @Shadow private float x, y, r, g, b, a;

    @Shadow private void init() { throw new AssertionError(); }

    @Redirect(method = "reload", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/render/TextRenderer;init()V"))
    private void gore$p05ReloadMetrics(TextRenderer font) {
        AsciiWidthOwner.reload(font, this::init);
    }

    @Inject(method = "reload", at = @At("TAIL"))
    private void gore$discardFontGeometry(ResourceManager manager, CallbackInfo callback) {
        if (!AsciiWidthOwner.ENABLED) HudTextBatch.fontReloaded();
    }

    @Shadow private float drawBasicGlyph(int index, boolean italic) { throw new AssertionError(); }
    @Shadow private float drawUnicodeGlyph(char letter, boolean italic) { throw new AssertionError(); }
    @Shadow private void drawLayer(String line, boolean shadow) { throw new AssertionError(); }

    @Redirect(method = "drawLayer(Ljava/lang/String;FFIZ)I", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/render/TextRenderer;drawLayer(Ljava/lang/String;Z)V"), require = 1, allow = 1)
    private void gore$batchLine(TextRenderer text, String line, boolean shadow) {
        if (TextLines.ON) {
            TextLines.Line kept = TextLines.draw(text, line, shadow, TextLines.color(r, g, b, a), x, y);
            if (kept != null) {
                x += kept.advance;
                int left = kept.left;
                GlStateManager.color4f((left & 255) / 255f, (left >> 8 & 255) / 255f, (left >> 16 & 255) / 255f, (left >>> 24) / 255f);
                return;
            }
        }
        if (!HudTextBatch.beginLayer(text, line, r, g, b, a)) { drawLayer(line, shadow); return; }
        try { drawLayer(line, shadow); } finally { HudTextBatch.endLayer(); }
    }

    @Redirect(method = "drawLayer(Ljava/lang/String;Z)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/render/platform/GlStateManager;color4f(FFFF)V"), require = 2, allow = 2)
    private void gore$codeColor(float red, float green, float blue, float alpha) {
        if (HudTextBatch.isLayer((TextRenderer) (Object) this)) HudTextBatch.layerColor(red, green, blue, alpha);
        else GlStateManager.color4f(red, green, blue, alpha);
    }

    @Redirect(method = "drawGlyph(CZ)F", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/render/TextRenderer;drawBasicGlyph(IZ)F"), require = 1, allow = 1)
    private float gore$queueGlyph(TextRenderer text, int index, boolean italic) {
        if (HudTextBatch.isLayer(text)) {
            if (italic) { HudTextBatch.breakLayer(); return drawBasicGlyph(index, true); }
            HudTextBatch.layerGlyph(textureManager, fontLocation, index, characterWidths[index], x, y);
            return characterWidths[index];
        }
        if (italic || !HudTextBatch.isActive(text)) return drawBasicGlyph(index, italic);
        HudTextBatch.glyph(textureManager, fontLocation, index, characterWidths[index], x, y, r, g, b, a);
        return characterWidths[index];
    }

    @Redirect(method = "drawGlyph(CZ)F", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/render/TextRenderer;drawUnicodeGlyph(CZ)F"), require = 1, allow = 1)
    private float gore$otherGlyph(TextRenderer text, char letter, boolean italic) {
        if (HudTextBatch.isLayer(text)) HudTextBatch.breakLayer();
        return drawUnicodeGlyph(letter, italic);
    }
}
