package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.party.Party;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.game.ChatScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keeps "/gp" and "/gorenick" on this side. Every other line goes to the server untouched. */
@Mixin(ChatScreen.class)
abstract class PartyCommandMixin extends Screen {
    @Inject(method = "sendMessage(Ljava/lang/String;)V", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void gore$party(String text, CallbackInfo ci) {
        if (!Party.command(minecraft, text) && !dev.goreclient.port1710.party.NickCheck.command(minecraft, text)) return;
        minecraft.gui.getChat().addRecentMessage(text);
        ci.cancel();
    }
}
