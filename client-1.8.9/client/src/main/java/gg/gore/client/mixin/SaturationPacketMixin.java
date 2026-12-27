package gg.gore.client.mixin;

import gg.gore.client.studio.Saturation;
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
    private void gore$saturation(PlayerHealthS2CPacket packet, CallbackInfo callback) {
        Minecraft game = Minecraft.getInstance();
        if (game.player != null) Saturation.told(game.player, packet.getHealth(), packet.getHunger(), packet.getSaturation());
    }
}
