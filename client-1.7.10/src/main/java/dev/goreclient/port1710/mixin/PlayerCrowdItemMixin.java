package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.performance.PlayerCrowd;
import net.minecraft.client.render.entity.PlayerRenderer;
import net.minecraft.entity.living.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** An item that PlayerCrowd has drawn already is not drawn again with the cape and the arrows. */
@Mixin(PlayerRenderer.class)
abstract class PlayerCrowdItemMixin {
    @Redirect(method = "renderMore(Lnet/minecraft/client/entity/living/player/ClientPlayerEntity;F)V", at = @At(value = "INVOKE", target =
        "Lnet/minecraft/entity/living/player/PlayerInventory;getSelectedItem()Lnet/minecraft/item/ItemStack;"), require = 1, allow = 1)
    private ItemStack gore1710$held(PlayerInventory inventory) { return PlayerCrowd.itemDone() ? null : inventory.getSelectedItem(); }
}
