package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.studio.Saturation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.network.handler.ClientPlayNetworkHandler;
import net.minecraft.network.packet.s2c.play.PlayerHealthS2CPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPlayNetworkHandler.class)
abstract class SaturationPacketMixin {
    @Inject(method = "handlePlayerHealth(Lnet/minecraft/network/packet/s2c/play/PlayerHealthS2CPacket;)V", at = @At("RETURN"), require = 1)
    private void gore1710$saturation(PlayerHealthS2CPacket packet, CallbackInfo callback) {
        Minecraft game = Minecraft.getInstance();
        if (game.player != null) Saturation.told(game.player, packet.getHealth(), packet.getHunger(), packet.getSaturation());
    }
}
