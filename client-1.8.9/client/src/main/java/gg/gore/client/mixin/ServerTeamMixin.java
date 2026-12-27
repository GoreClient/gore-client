package gg.gore.client.mixin;

import gg.gore.client.party.ServerTeam;
import net.minecraft.client.network.handler.ClientPlayNetworkHandler;
import net.minecraft.network.packet.s2c.play.CustomPayloadS2CPacket;
import net.minecraft.network.packet.s2c.play.LoginS2CPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Reads the server's own team messages. Vanilla still gets every message as it came. */
@Mixin(ClientPlayNetworkHandler.class)
abstract class ServerTeamMixin {
    @Inject(method = "handleLogin(Lnet/minecraft/network/packet/s2c/play/LoginS2CPacket;)V", at = @At("TAIL"), require = 1, allow = 1)
    private void gore$joined(LoginS2CPacket packet, CallbackInfo ci) { ServerTeam.joined(); }

    // The first getChannel() comes after the jump to the game's own thread.
    @Inject(method = "handleCustomPayload(Lnet/minecraft/network/packet/s2c/play/CustomPayloadS2CPacket;)V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/network/packet/s2c/play/CustomPayloadS2CPacket;getChannel()Ljava/lang/String;", ordinal = 0), require = 1, allow = 1)
    private void gore$team(CustomPayloadS2CPacket packet, CallbackInfo ci) {
        if (!ServerTeam.ours(packet.getChannel())) return;
        net.minecraft.network.PacketByteBuf from = packet.getData();
        byte[] data = new byte[from.readableBytes()];
        from.getBytes(from.readerIndex(), data);
        ServerTeam.receive(packet.getChannel(), data);
    }
}
