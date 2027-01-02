package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.clips.Clips;
import dev.goreclient.port1710.clips.Moment;
import io.netty.channel.ChannelHandlerContext;
import net.minecraft.network.Connection;
import net.minecraft.network.packet.Packet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The same for a world of your own, where packets are handed over whole. */
@Mixin(Connection.class)
abstract class ClipLocalMixin {
    @org.spongepowered.asm.mixin.Final @Shadow private boolean isClient;
    @Shadow public abstract boolean isLocal();
    @Inject(method = "channelRead0(Lio/netty/channel/ChannelHandlerContext;Lnet/minecraft/network/packet/Packet;)V", at = @At("HEAD"), require = 1)
    private void gore$clip(ChannelHandlerContext context, Packet packet, CallbackInfo ci) {
        if (Clips.on() && isClient && isLocal()) Moment.local(context.channel(), packet);
    }
}
