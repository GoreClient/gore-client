package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.studio.ServerSrv;
import net.minecraft.client.network.ServerAddress;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Replaces only the DNS lookup, which vanilla makes for port 25565. */
@Mixin(ServerAddress.class)
abstract class ServerAddressMixin {
    @Inject(method = "parseAddress(Ljava/lang/String;)[Ljava/lang/String;",
            at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private static void gore$srv(String host, CallbackInfoReturnable<String[]> ci) {
        ci.setReturnValue(ServerSrv.parse(host));
    }
}
