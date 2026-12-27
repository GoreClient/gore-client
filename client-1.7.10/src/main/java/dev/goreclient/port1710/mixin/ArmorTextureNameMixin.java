package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.performance.RepeatedText;
import net.minecraft.client.render.entity.UndeadMobRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Joins the name of an armour picture directly. Vanilla runs String.format for every worn piece on every frame. */
@Mixin(UndeadMobRenderer.class)
abstract class ArmorTextureNameMixin {
    @Redirect(method = "getTextureLocation(Lnet/minecraft/item/ArmorItem;ILjava/lang/String;)Lnet/minecraft/client/resource/Identifier;", at = @At(value = "INVOKE",
        target = "Ljava/lang/String;format(Ljava/lang/String;[Ljava/lang/Object;)Ljava/lang/String;", remap = false), require = 2, allow = 2)
    private static String gore$name(String pattern, Object[] parts) {
        String name = RepeatedText.armor(pattern, parts);
        if (name != null) return name;
        return String.format(pattern, parts);
    }
}
