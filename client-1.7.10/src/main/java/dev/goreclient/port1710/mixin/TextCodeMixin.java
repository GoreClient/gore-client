package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.performance.RepeatedText;
import net.minecraft.client.render.TextRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** The game makes a lower-case copy of the whole line for every colour code in it. One copy per line is enough. */
@Mixin(TextRenderer.class)
abstract class TextCodeMixin {
    @Redirect(method = "drawLayer", at = @At(value = "INVOKE", target = "Ljava/lang/String;toLowerCase()Ljava/lang/String;", remap = false), require = 1, allow = 1)
    private String gore$lowerOnce(String line) { return RepeatedText.lower(line, java.util.Locale.ROOT); }
}
