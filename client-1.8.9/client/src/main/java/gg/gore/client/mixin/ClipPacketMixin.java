package gg.gore.client.mixin;

import gg.gore.client.clips.Clips;
import gg.gore.client.clips.Moment;
import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelHandlerContext;
import java.util.List;
import net.minecraft.network.Connection;
import net.minecraft.network.NetworkProtocol;
import net.minecraft.network.PacketDecoder;
import net.minecraft.network.PacketFlow;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Clips write down what the server sends. The game still gets every packet as it came. */
@Mixin(PacketDecoder.class)
abstract class ClipPacketMixin {
    @Shadow @Final private PacketFlow flow;
    @Inject(method = "decode", at = @At("HEAD"), require = 1, remap = false)
    private void gore$clip(ChannelHandlerContext context, ByteBuf in, List<Object> out, CallbackInfo ci) {
        if (Clips.on() && flow == PacketFlow.CLIENTBOUND && context.channel().attr(Connection.PROTOCOL).get() == NetworkProtocol.PLAY)
            Moment.remote(context.channel(), in);
    }
}
