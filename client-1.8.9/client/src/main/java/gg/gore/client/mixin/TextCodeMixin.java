package gg.gore.client.mixin;

import gg.gore.client.performance.RepeatedText;
import java.util.Locale;
import net.minecraft.client.render.TextRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** The game makes a lower-case copy of the whole line for every colour code in it. One copy per line is enough. */
@Mixin(TextRenderer.class)
abstract class TextCodeMixin {
    @Redirect(method = "drawLayer", at = @At(value = "INVOKE", target = "Ljava/lang/String;toLowerCase(Ljava/util/Locale;)Ljava/lang/String;", remap = false), require = 1, allow = 1)
    private String gore$lowerOnce(String line, Locale locale) { return RepeatedText.lower(line, locale); }
}
