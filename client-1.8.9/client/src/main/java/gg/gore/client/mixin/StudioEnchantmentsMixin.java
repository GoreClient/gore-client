package gg.gore.client.mixin;

import gg.gore.client.studio.StudioConfig.Mod;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.locale.I18n;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Enchantment.class)
abstract class StudioEnchantmentsMixin {
    @Inject(method="getName(I)Ljava/lang/String;",at=@At("RETURN"),cancellable=true)
    private void gore$numericLevel(int level,CallbackInfoReturnable<String> ci){
        if(!Mod.ENCHANT_LEVELS.enabled)return;
        String name=ci.getReturnValue();
        String suffix=" "+I18n.translate("enchantment.level."+level);
        // Preserve localized names and any custom text that replaced the vanilla suffix.
        if(!name.endsWith(suffix))return;
        String prefix=name.substring(0,name.length()-suffix.length());
        if(level==1&&Mod.ENCHANT_LEVELS.get(0)!=0){
            ci.setReturnValue(prefix);
        }else{
            ci.setReturnValue(prefix+(Mod.ENCHANT_LEVELS.get(1)!=0?" ("+level+")":" "+level));
        }
    }
}
