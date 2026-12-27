package gg.gore.client.mixin;

import gg.gore.client.performance.ArmorTextureIdentifiers;
import gg.gore.client.performance.ItemRunStackGuard;
import java.lang.reflect.Method;
import java.util.Map;
import net.minecraft.client.render.entity.layer.AbstractArmorLayer;
import net.minecraft.item.ArmorItem;
import net.minecraft.resource.Identifier;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(AbstractArmorLayer.class)
abstract class ArmorTextureIdentifierMixin {
    @Shadow @Final private static Map<String, Identifier> TEXTURE_CACHE;
    @Unique private static final boolean gore$p04ArmorIds = Boolean.getBoolean("gore.performance.p04ArmorTextureIds")
            && !Boolean.getBoolean("gore.performance.p04ArmorTextureIds.forceOff")
            && ItemRunStackGuard.allowed() && gore$p04ArmorBoundaryClear();
    @Unique private final ArmorTextureIdentifiers gore$p04ArmorKeys = gore$p04ArmorIds ? new ArmorTextureIdentifiers() : null;

    @Unique private static boolean gore$p04ArmorBoundaryClear() {
        try {
            for (Method method : AbstractArmorLayer.class.getDeclaredMethods()) {
                // The audited full stack already has an active Sarcio armor identifier cache.
                if (method.getName().endsWith("sarcio$cacheArmorTexture")) return false;
            }
            return true;
        } catch (RuntimeException | LinkageError unavailable) {
            return false;
        }
    }

    @Inject(method = "getArmorTexture(Lnet/minecraft/item/ArmorItem;ZLjava/lang/String;)Lnet/minecraft/resource/Identifier;",
            at = @At("HEAD"), cancellable = true)
    private void gore$p04LookupArmor(ArmorItem armor, boolean inner, String suffix, CallbackInfoReturnable<Identifier> ci) {
        if (gore$p04ArmorKeys == null) return;
        Identifier cached = gore$p04ArmorKeys.find(TEXTURE_CACHE, armor, inner, suffix);
        if (cached != null) ci.setReturnValue(cached);
    }
}
