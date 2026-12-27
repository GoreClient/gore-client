package gg.gore.client.mixin;

import gg.gore.client.performance.ItemLists;
import net.minecraft.client.render.entity.ItemRenderer;
import net.minecraft.client.resource.model.BakedModel;
import net.minecraft.item.ItemStack;
import net.minecraft.client.resource.manager.ResourceManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemRenderer.class)
abstract class ItemListMixin {
    @Inject(method = "render(Lnet/minecraft/client/resource/model/BakedModel;ILnet/minecraft/item/ItemStack;)V", at = @At("HEAD"),
        cancellable = true, require = 1)
    private void gore$remembered(BakedModel model, int color, ItemStack stack, CallbackInfo callback) {
        if (ItemLists.draw(model, color, stack)) callback.cancel();
    }

    @Inject(method = "reload", at = @At("HEAD"), require = 1)
    private void gore$forget(ResourceManager resources, CallbackInfo callback) { ItemLists.reload(); }
}
