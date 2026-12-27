package gg.gore.client.mixin;

import java.io.File;
import java.io.IOException;
import net.minecraft.client.Minecraft;
import net.minecraft.client.network.handler.ClientPlayNetworkHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * A server may name a pack inside the player's own worlds ("level://world/resources.zip"). Vanilla follows any path, so
 * the answer told a server whether some file exists on the PC. Other paths now always count as missing.
 */
@Mixin(ClientPlayNetworkHandler.class)
abstract class WorldPackPathMixin {
    @Redirect(method = "handleResourcePack(Lnet/minecraft/network/packet/s2c/play/ResourcePackS2CPacket;)V",
        at = @At(value = "INVOKE", target = "Ljava/io/File;isFile()Z", remap = false), require = 1, allow = 1)
    private boolean gore$onlyWorldPacks(File pack) {
        if (!pack.getName().equals("resources.zip")) return false;
        try {
            File world = pack.getCanonicalFile().getParentFile();
            File saves = new File(Minecraft.getInstance().gameDir, "saves").getCanonicalFile();
            return world != null && saves.equals(world.getParentFile()) && pack.isFile();
        } catch (IOException unreadable) {
            return false;
        }
    }
}
