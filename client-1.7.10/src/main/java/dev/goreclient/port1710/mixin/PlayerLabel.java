package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.studio.StudioColors;
import dev.goreclient.port1710.studio.GoreCloudCosmetics;
import dev.goreclient.port1710.performance.NameTags;
import dev.goreclient.port1710.studio.PeerMark;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.GL11;
import dev.goreclient.port1710.studio.StudioConfig.Mod;
import net.minecraft.client.render.TextRenderer;
import net.minecraft.client.render.entity.EntityRenderDispatcher;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.entity.Entity;
import net.minecraft.entity.living.player.PlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.*;

import dev.goreclient.port1710.studio.NameplateStyle;
import net.minecraft.client.render.vertex.Tesselator;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Player names only: never the score line, other entities, or the occluded pass. */
@Mixin(EntityRenderer.class)
abstract class PlayerLabel {
    @Shadow protected EntityRenderDispatcher dispatcher;
    @Shadow public abstract TextRenderer getTextRenderer();

    @Unique private static boolean gore1710$badge(Minecraft game,Entity actor,String text,boolean style){
        if(!PeerMark.showBadge()||game.player==null||game.world==null||actor.world!=game.world
                ||actor.isInvisibleTo(game.player))return false;
        return actor==game.player?
            text==PeerMark.ownLine && style && Mod.NAMETAGS.get(1)!=0 && Mod.NAMETAGS.get(2)!=0
            && game.camera==actor && game.options.perspective!=0 && Minecraft.isDisplayGui()
            && !game.options.hideGui && actor.rider==null && GoreCloudCosmetics.viewing()
            : GoreCloudCosmetics.badge(game,(PlayerEntity)actor);
    }

    /** With the Vulkan engine the whole tag is ready corners, see NameTags. */
    @Inject(method="renderNameTag(Lnet/minecraft/entity/Entity;Ljava/lang/String;DDDI)V",at=@At("HEAD"),cancellable=true,require=1)
    private void gore1710$native(Entity actor,String value,double x,double y,double z,int range,CallbackInfo ci){
        if(!NameTags.ON)return;
        if(actor.squaredDistanceTo(dispatcher.camera)>range*range){ci.cancel();return;}
        TextRenderer font=getTextRenderer();
        int up=value.equals("deadmau5")?-10:0;
        boolean style=PeerMark.styled(actor);
        if(!NameTags.begin(font,value,up,(float)x,(float)y+actor.height+0.5f,(float)z,dispatcher.cameraYaw,dispatcher.cameraPitch,style))return;
        Minecraft game=Minecraft.getInstance();
        if(actor==PeerMark.scope&&gore1710$badge(game,actor,value,style)){
            NameTags.pose();
            int size=style?Mod.NAMETAGS.get(3):12,pad=style?Mod.NAMETAGS.get(8):1;
            PeerMark.draw(game,-font.getWidth(value)/2-size-pad-1,up+4-size/2,size,true);
            GL11.glPopMatrix();
        }
        NameTags.end();
        ci.cancel();
    }

    @Inject(method="renderNameTag(Lnet/minecraft/entity/Entity;Ljava/lang/String;DDDI)V",
            at=@At(value="INVOKE",target="Lorg/lwjgl/opengl/GL11;glScalef(FFF)V",
                     remap=false,shift=At.Shift.AFTER),require=1,allow=1)
    private void gore1710$namePose(Entity actor,String value,double x,double y,double z,int range,CallbackInfo ci) {
        if(!PeerMark.styled(actor))return;
        float scale=NameplateStyle.scale();
        GL11.glTranslatef(0,-NameplateStyle.height(),0);
        GL11.glScalef(scale,scale,1f);
    }

    @Redirect(method="renderNameTag(Lnet/minecraft/entity/Entity;Ljava/lang/String;DDDI)V",
            at=@At(value="INVOKE",target="Lnet/minecraft/client/render/vertex/Tesselator;color(FFFF)V"),
            require=1,allow=1)
    private void gore1710$nameBackdrop(Tesselator batch,float r,float g,float b,float a,
            Entity actor,String name,double x,double y,double z,int range) {
        batch.color(r,g,b,PeerMark.styled(actor)?0f:a);
    }

    // It would be invisible now, so its corners are left out and nothing is sent.
    @Redirect(method="renderNameTag(Lnet/minecraft/entity/Entity;Ljava/lang/String;DDDI)V",
            at=@At(value="INVOKE",target="Lnet/minecraft/client/render/vertex/Tesselator;vertex(DDD)V"),
            require=4,allow=4)
    private void gore1710$nameCorner(Tesselator batch,double cx,double cy,double cz,
            Entity actor,String name,double x,double y,double z,int range) {
        if(!PeerMark.styled(actor))batch.vertex(cx,cy,cz);
    }

    @Redirect(method="renderNameTag(Lnet/minecraft/entity/Entity;Ljava/lang/String;DDDI)V",
            at=@At(value="INVOKE",ordinal=1,target="Lnet/minecraft/client/render/TextRenderer;draw(Ljava/lang/String;III)I"),
            require=1,allow=1)
    private int gore1710$visible(TextRenderer font,String text,int x,int y,int color,
        Entity actor,String value,double dx,double dy,double dz,int range) {
        if(actor==null||actor!=PeerMark.scope||text==null)
            return font.draw(text,x,y,color);
        Minecraft game=Minecraft.getInstance();
        boolean style=PeerMark.styled(actor);
        if(style){
            color=StudioColors.tintText(color,Mod.NAMETAGS.get(0));
            NameplateStyle.plate(x,y,font.getWidth(text));
        }
        int end=style&&NameplateStyle.shadow()?font.drawWithShadow(text,x,y,color):font.draw(text,x,y,color);
        if(gore1710$badge(game,actor,text,style)){
            int size=style?Mod.NAMETAGS.get(3):12;
            int pad=style?Mod.NAMETAGS.get(8):1;
            PeerMark.draw(game,x-size-pad-1,y+4-size/2,size,true);
        }
        return end;
    }
}
