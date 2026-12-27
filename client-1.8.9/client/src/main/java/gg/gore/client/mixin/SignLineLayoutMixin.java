package gg.gore.client.mixin;

import gg.gore.client.performance.SignLineLayout;
import java.util.List;
import net.minecraft.client.render.TextRenderUtils;
import net.minecraft.client.render.TextRenderer;
import net.minecraft.client.render.block.entity.SignRenderer;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(SignRenderer.class)
abstract class SignLineLayoutMixin {
    @Unique private final SignLineLayout gore$signLines = SignLineLayout.ENABLED ? new SignLineLayout() : null;

    @Redirect(method = "render(Lnet/minecraft/block/entity/SignBlockEntity;DDDFI)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/render/TextRenderUtils;wrapText(Lnet/minecraft/text/Text;ILnet/minecraft/client/render/TextRenderer;ZZ)Ljava/util/List;"), require = 1)
    private List<Text> gore$signWrap(Text line, int width, TextRenderer font, boolean trimSpace, boolean keepColors) {
        return gore$signLines == null ? TextRenderUtils.wrapText(line, width, font, trimSpace, keepColors)
                : gore$signLines.wrap(line, width, font, trimSpace, keepColors);
    }

    @Redirect(method = "render(Lnet/minecraft/block/entity/SignBlockEntity;DDDFI)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/text/Text;getFormattedString()Ljava/lang/String;"), require = 1)
    private String gore$signFormatted(Text first) {
        return gore$signLines == null ? first.getFormattedString() : gore$signLines.formatted(first);
    }
}
