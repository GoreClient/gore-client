package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.studio.ConnectFallback;
import dev.goreclient.port1710.studio.ServerSrv;
import net.minecraft.client.gui.screen.menu.multiplayer.ConnectScreen;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Looks the server up on the connector thread, for the server list and for --server, which vanilla never looks up. */
@Mixin(targets = "net.minecraft.client.gui.screen.menu.multiplayer.ConnectScreen__04471202")
abstract class ConnectWorkerMixin {
    @Shadow @Final @Mutable private String f_86280704; // host
    @Shadow @Final @Mutable private int f_76917871; // port
    @Shadow @Final private ConnectScreen f_42681527;

    @Inject(method = "run()V", at = @At("HEAD"), require = 1, allow = 1)
    private void gore$srv(CallbackInfo ci) {
        if (f_76917871 != 25565) return;
        String[] target = ServerSrv.find(f_86280704);
        if (target == null) {
            ((ConnectFallback) f_42681527).gore$dnsFailed(f_86280704);
            return;
        }
        if (!target[0].equals(f_86280704)) System.out.println("[Gore] " + f_86280704 + " is served by " + target[0] + ", " + target[1]);
        f_86280704 = target[0];
        f_76917871 = Integer.parseInt(target[1]);
    }
}
