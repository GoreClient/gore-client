package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.studio.ConnectFallback;
import dev.goreclient.port1710.studio.ServerSrv;
import java.util.concurrent.CancellationException;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.gui.screen.menu.multiplayer.ConnectScreen;
import net.minecraft.client.gui.screen.menu.multiplayer.DisconnectedScreen;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.network.ServerAddress;
import net.minecraft.network.Connection;
import net.minecraft.text.LiteralText;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ConnectScreen.class)
abstract class ConnectScreenMixin extends Screen implements ConnectFallback {
    @Shadow @Final private Screen parent;
    @Shadow private Connection connection;
    @Shadow private boolean aborted;
    @Unique private volatile String gore$unresolved;
    @Unique private long gore$unresolvedAt;

    // ConnectWorkerMixin looks the name up on the connector thread, so the window never freezes on DNS.
    @Redirect(method = "<init>(Lnet/minecraft/client/gui/screen/Screen;Lnet/minecraft/client/Minecraft;Lnet/minecraft/client/options/ServerListEntry;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/network/ServerAddress;parse(Ljava/lang/String;)Lnet/minecraft/client/network/ServerAddress;"),
            require = 1, allow = 1)
    private ServerAddress gore$parseOnly(String input) {
        return ServerSrv.withoutLookup(() -> ServerAddress.parse(input));
    }

    // Vanilla forgets the server on --server starts, and Quick join is one. Without it there are no shared looks,
    // no resource pack prompt and no server waypoints.
    @Inject(method = "<init>(Lnet/minecraft/client/gui/screen/Screen;Lnet/minecraft/client/Minecraft;Ljava/lang/String;I)V",
            at = @At("RETURN"), require = 1, allow = 1)
    private void gore$rememberServer(Screen from, net.minecraft.client.Minecraft game, String host, int port, CallbackInfo ci) {
        game.setCurrentServerEntry(new net.minecraft.client.options.ServerListEntry(host, port == 25565 ? host : host + ":" + port, false));
    }

    @Override public void gore$dnsFailed(String host) {
        gore$unresolvedAt = System.nanoTime();
        gore$unresolved = host;
    }

    /** Without DNS the plain name may be a website that never answers. Say so after 8 s, not after Netty's 30. */
    @Inject(method = "tick()V", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void gore$giveUp(CallbackInfo ci) {
        String host = gore$unresolved;
        if (host == null || connection != null || aborted
                || System.nanoTime() - gore$unresolvedAt < TimeUnit.SECONDS.toNanos(8)) return;
        aborted = true;
        minecraft.openScreen(new DisconnectedScreen(parent, "connect.failed", new LiteralText(
                "Your DNS server did not answer the lookup for " + host + ". Check your internet connection and try again.")));
        ci.cancel();
    }

    /** The connector thread hands over its open connection here. Vanilla would log in even after Cancel. */
    @Inject(method = "m_48258290(Lnet/minecraft/client/gui/screen/menu/multiplayer/ConnectScreen;Lnet/minecraft/network/Connection;)Lnet/minecraft/network/Connection;",
            at = @At("HEAD"), require = 1, allow = 1)
    private static void gore$dropCancelled(ConnectScreen self, Connection opened, CallbackInfoReturnable<Connection> ci) {
        if (!((ConnectScreenMixin) (Object) self).aborted) return;
        opened.disconnect(new LiteralText("Cancelled"));
        throw new CancellationException("Cancelled"); // Vanilla catches this and sees the abort.
    }
}
