package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.performance.TextLines;
import net.minecraft.client.render.TextRenderer;
import net.minecraft.client.render.texture.TextureManager;
import net.minecraft.client.resource.Identifier;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(TextRenderer.class)
abstract class TextLinesMixin implements TextLines.Font {
    @Shadow private int[] characterWidths;
    @Shadow private byte[] glyphSizes;
    @Shadow private int[] colors;
    @Shadow @Final private Identifier fontLocation;
    @Shadow @Final private TextureManager textureManager;
    @Shadow private boolean bold, italic, underlined, strikethrough, obfuscated;
    @Shadow private Identifier getFontPage(int page) { throw new AssertionError(); }

    @Override public int[] gore$widths() { return characterWidths; }
    @Override public byte[] gore$sizes() { return glyphSizes; }
    @Override public int[] gore$colors() { return colors; }
    @Override public Identifier gore$letters() { return fontLocation; }
    @Override public Identifier gore$page(int page) { return getFontPage(page); }
    @Override public TextureManager gore$textures() { return textureManager; }
    @Override public int gore$style() { return (bold ? 1 : 0) | (italic ? 2 : 0) | (underlined ? 4 : 0) | (strikethrough ? 8 : 0) | (obfuscated ? 16 : 0); }

    @Override public void gore$style(int bits) {
        bold = (bits & 1) != 0;
        italic = (bits & 2) != 0;
        underlined = (bits & 4) != 0;
        strikethrough = (bits & 8) != 0;
        obfuscated = (bits & 16) != 0;
    }

    @Inject(method = "reload", at = @At("RETURN"), require = 1)
    private void gore1710$newLetters(CallbackInfo callback) { TextLines.clear(); }
}
