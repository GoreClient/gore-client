package gg.gore.client.mixin;

import gg.gore.client.party.Party;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keeps "/gp" and "/gorenick" on this side. Every other line goes to the server untouched. */
@Mixin(Screen.class)
abstract class PartyCommandMixin {
    @Shadow protected Minecraft minecraft;

    @Inject(method = "sendChatMessage(Ljava/lang/String;Z)V", at = @At("HEAD"), cancellable = true)
    private void gore$party(String text, boolean remember, CallbackInfo ci) {
        if (!Party.command(minecraft, text) && !gg.gore.client.party.NickCheck.command(minecraft, text)) return;
        if (remember) minecraft.gui.getChat().addRecentMessage(text);
        ci.cancel();
    }
}
