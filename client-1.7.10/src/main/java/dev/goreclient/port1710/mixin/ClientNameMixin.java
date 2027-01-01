package dev.goreclient.port1710.mixin;

import net.minecraft.client.ClientBrandRetriever;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The name every client tells a server when it joins. The mod loader makes it "fabric", which servers know only from much newer
 * games, so some take us for one behind a version translator. We say who we are.
 */
@Mixin(ClientBrandRetriever.class)
abstract class ClientNameMixin {
    @Inject(method = "getClientModName()Ljava/lang/String;", at = @At("RETURN"), cancellable = true, require = 1)
    private static void gore$name(CallbackInfoReturnable<String> callback) {
        callback.setReturnValue("gore");
    }
}
