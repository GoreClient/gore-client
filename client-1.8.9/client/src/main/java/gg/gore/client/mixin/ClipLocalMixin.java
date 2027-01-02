package gg.gore.client.mixin;

import gg.gore.client.clips.Clips;
import gg.gore.client.clips.Moment;
import io.netty.channel.ChannelHandlerContext;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketFlow;
import net.minecraft.network.packet.Packet;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The same for a world of your own, where packets are handed over whole. */
@Mixin(Connection.class)
abstract class ClipLocalMixin {
    @Shadow @Final private PacketFlow flow;
    @Shadow public abstract boolean isLocal();
    @Inject(method = "channelRead0(Lio/netty/channel/ChannelHandlerContext;Lnet/minecraft/network/packet/Packet;)V", at = @At("HEAD"), require = 1)
    private void gore$clip(ChannelHandlerContext context, Packet<?> packet, CallbackInfo ci) {
        if (Clips.on() && flow == PacketFlow.CLIENTBOUND && isLocal()) Moment.local(context.channel(), packet);
    }
}
