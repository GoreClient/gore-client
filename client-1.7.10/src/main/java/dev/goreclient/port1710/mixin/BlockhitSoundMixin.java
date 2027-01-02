package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.studio.BlockhitSound;
import net.minecraft.client.Minecraft;
import net.minecraft.client.network.handler.ClientPlayNetworkHandler;
import net.minecraft.network.packet.s2c.play.EntityEventS2CPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Event 2 is the red flash of somebody who was hurt. */
@Mixin(ClientPlayNetworkHandler.class)
abstract class BlockhitSoundMixin {
    @Inject(method = "handleEntityEvent(Lnet/minecraft/network/packet/s2c/play/EntityEventS2CPacket;)V", at = @At("RETURN"), require = 1)
    private void gore$hurt(EntityEventS2CPacket packet, CallbackInfo callback) {
        Minecraft game = Minecraft.getInstance();
        if (packet.getEvent() == 2 && game.world != null) BlockhitSound.hurt(game, packet.getEntity(game.world));
    }
}
