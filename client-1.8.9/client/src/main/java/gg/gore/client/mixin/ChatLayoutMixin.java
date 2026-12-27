package gg.gore.client.mixin;

import gg.gore.client.performance.p05.LiteralRenderTextCache;
import net.minecraft.client.gui.chat.ChatGui;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ChatGui.class)
abstract class ChatLayoutMixin {
    @Unique private static final boolean gore$p05ChatEnabled = Boolean.getBoolean("gore.performance.p05ChatText")
            && !Boolean.getBoolean("gore.performance.p05ChatText.forceOff");
    @Unique private LiteralRenderTextCache gore$p05ChatCache;

    @Redirect(method = "render(I)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/text/Text;getFormattedString()Ljava/lang/String;"))
    private String gore$p05ChatText(Text text) {
        if (!gore$p05ChatEnabled) return text.getFormattedString();
        if (gore$p05ChatCache == null) gore$p05ChatCache = new LiteralRenderTextCache();
        return gore$p05ChatCache.format(text);
    }

    @Inject(method = {"clear", "reset"}, at = @At("HEAD"))
    private void gore$p05ChatReset(CallbackInfo ci) {
        if (gore$p05ChatCache != null) gore$p05ChatCache.clear();
    }
}
