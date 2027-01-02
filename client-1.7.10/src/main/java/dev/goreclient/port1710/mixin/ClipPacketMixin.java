package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.clips.Clips;
import dev.goreclient.port1710.clips.Moment;
import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelHandlerContext;
import java.util.List;
import net.minecraft.network.Connection;
import net.minecraft.network.NetworkProtocol;
import net.minecraft.network.PacketDecoder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Clips write down what the server sends. The game still gets every packet as it came. */
@Mixin(PacketDecoder.class)
abstract class ClipPacketMixin {
    @Inject(method = "decode", at = @At("HEAD"), require = 1, remap = false)
    private void gore$clip(ChannelHandlerContext context, ByteBuf in, List out, CallbackInfo ci) {
        if (Clips.on() && context.channel().attr(Connection.RECEIVABLE_PACKETS).get() == NetworkProtocol.PLAY.getS2CPackets())
            Moment.remote(context.channel(), in);
    }
}
