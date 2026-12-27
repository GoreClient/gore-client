package dev.goreclient.port1710.mixin;

import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Lets go of a singleplayer world after it has closed. Vanilla keeps the whole server in memory until the next one starts,
 * and while it does, a player head that has only a name can start a web lookup in the middle of a frame.
 */
@Mixin(MinecraftServer.class)
abstract class ClosedServerMixin {
    @Shadow private static MinecraftServer instance;

    @Inject(method = "run()V", at = @At("RETURN"))
    private void gore$letGo(CallbackInfo ci) {
        if (instance == (Object) this) instance = null;
    }
}
