package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.studio.StudioColors;
import dev.goreclient.port1710.studio.StudioConfig.Mod;
import net.minecraft.client.render.TextRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.client.render.entity.EntityRenderer;
import dev.goreclient.port1710.studio.PeerMark;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import net.minecraft.client.render.entity.LivingEntityRenderer;
import net.minecraft.entity.living.LivingEntity;
import net.minecraft.entity.living.player.PlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

/** Leave other players' vanilla visibility, distance and alpha gates intact. */
@Mixin(LivingEntityRenderer.class)
abstract class SneakingLabel extends EntityRenderer {
    @Inject(method="shouldRenderNameTag(Lnet/minecraft/entity/living/LivingEntity;)Z",
        at=@At("RETURN"),cancellable=true,require=1,allow=1)
    private void gore1710$ownName(LivingEntity actor,CallbackInfoReturnable<Boolean> result){
        if(!Mod.NAMETAGS.enabled||Mod.NAMETAGS.get(1)==0||result.getReturnValue())return;
        Minecraft game=Minecraft.getInstance();
        if(actor!=null&&actor==game.player&&game.camera==actor&&game.world!=null&&actor.world==game.world
            &&game.options.perspective!=0&&Minecraft.isDisplayGui()&&!game.options.hideGui
            &&!actor.isInvisible()&&!actor.isInvisibleTo(game.player)&&!actor.isSneaking()&&actor.rider==null)
            result.setReturnValue(true);
    }

    // PlayerRenderer draws the score using the lower overload directly, before
    // calling this LivingEntityRenderer path for the actual formatted name.
    @Redirect(method="renderNameTag(Lnet/minecraft/entity/living/LivingEntity;DDDLjava/lang/String;FD)V",
        at=@At(value="INVOKE",target="Lnet/minecraft/client/render/entity/LivingEntityRenderer;renderNameTag(Lnet/minecraft/entity/Entity;Ljava/lang/String;DDDI)V"),
        require=2,allow=2)
    private void gore1710$nameScope(LivingEntityRenderer renderer,Entity actor,String name,double x,double y,double z,int range){
        String previous=PeerMark.ownLine;
        Entity previousSubject=PeerMark.scope;
        PeerMark.scope=actor instanceof PlayerEntity && !actor.isInvisible() && !actor.isSneaking()?actor:null;
        PeerMark.ownLine=actor==Minecraft.getInstance().player?name:null;
        try{
            renderNameTag(actor,name,x,y,z,range);
        }finally{
            PeerMark.scope=previousSubject;
            PeerMark.ownLine=previous;
        }
    }

    @Redirect(method="renderNameTag(Lnet/minecraft/entity/living/LivingEntity;DDD)V",
        at=@At(value="INVOKE",target="Lnet/minecraft/client/render/TextRenderer;draw(Ljava/lang/String;III)I"),
        require=1,allow=1)
    private int gore1710$SneakingLabel(TextRenderer font,String text,int x,int y,int color,
        LivingEntity actor,double dx,double dy,double dz) {
        if(Mod.NAMETAGS.enabled && actor instanceof PlayerEntity && text!=null) {
            String name=((PlayerEntity)actor).getGameProfile().getName();
            if(name!=null && !name.isEmpty() && text.contains(name))
                color=StudioColors.tintText(color,Mod.NAMETAGS.get(0));
        }
        return font.draw(text,x,y,color);
    }
}
