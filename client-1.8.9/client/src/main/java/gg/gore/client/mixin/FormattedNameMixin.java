package gg.gore.client.mixin;

import gg.gore.client.performance.RenderOptions;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.client.render.entity.LivingEntityRenderer;
import net.minecraft.text.LiteralText;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(LivingEntityRenderer.class)
abstract class FormattedNameMixin {
    @Unique private static final Map<String, String> gore$names = new LinkedHashMap<>();

    @org.spongepowered.asm.mixin.injection.Inject(
        method="shouldRenderNameTag(Lnet/minecraft/entity/living/LivingEntity;)Z",
        at=@At("RETURN"),cancellable=true)
    private void gore$ownName(net.minecraft.entity.living.LivingEntity subject,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> result){
        gg.gore.client.studio.StudioConfig.Mod tags=gg.gore.client.studio.StudioConfig.Mod.NAMETAGS;
        if(!tags.enabled||tags.get(9)==0||result.getReturnValue())return;
        net.minecraft.client.Minecraft game=net.minecraft.client.Minecraft.getInstance();
        if(subject==game.player&&game.getCamera()==subject&&game.options.perspective!=0
                &&net.minecraft.client.Minecraft.isDisplayGui()&&!game.options.hideGui
                &&!subject.isInvisible()&&!subject.isSneaking()&&!game.player.isSpectator()
                &&subject.rider==null)result.setReturnValue(true);
    }

    @Redirect(method = "renderNameTag(Lnet/minecraft/entity/living/LivingEntity;DDD)V", at = @At(value = "INVOKE", target =
        "Lnet/minecraft/text/Text;getFormattedString()Ljava/lang/String;"))
    private String gore$reuseFormattedName(Text name) {
        if (!RenderOptions.Feature.NAMETAGS.enabled() || name.getClass() != LiteralText.class || !name.getSiblings().isEmpty() ||
                !name.getStyle().asString().isEmpty()) return name.getFormattedString();
        String key = ((LiteralText) name).getRawString();
        if (key.length() > 80) return name.getFormattedString();
        String cached = gore$names.get(key);
        if (cached != null) return cached;
        String formatted = name.getFormattedString();
        if (gore$names.size() == 128) gore$names.remove(gore$names.keySet().iterator().next());
        gore$names.put(key, formatted);
        return formatted;
    }
}
