package gg.gore.client.mixin;

import gg.gore.client.performance.RepeatedText;
import net.minecraft.client.render.entity.layer.AbstractArmorLayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Joins the name of an armour picture directly. Vanilla runs String.format for every worn piece on every frame. */
@Mixin(AbstractArmorLayer.class)
abstract class ArmorTextureNameMixin {
    @Redirect(method = "getArmorTexture(Lnet/minecraft/item/ArmorItem;ZLjava/lang/String;)Lnet/minecraft/resource/Identifier;", at = @At(value = "INVOKE",
        target = "Ljava/lang/String;format(Ljava/lang/String;[Ljava/lang/Object;)Ljava/lang/String;", remap = false), require = 2, allow = 2)
    private String gore$name(String pattern, Object[] parts) {
        String name = RepeatedText.armor(pattern, parts);
        if (name != null) return name;
        return String.format(pattern, parts);
    }
}
