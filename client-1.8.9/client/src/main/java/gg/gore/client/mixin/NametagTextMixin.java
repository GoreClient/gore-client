package gg.gore.client.mixin;

import gg.gore.client.hud.HudTextBatch;
import gg.gore.client.performance.NameTags;
import gg.gore.client.performance.RenderOptions;
import gg.gore.client.studio.GorePeerAppearance;
import gg.gore.client.studio.NameplateStyle;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.client.render.vertex.BufferBuilder;
import net.minecraft.client.render.vertex.Tesselator;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import gg.gore.client.studio.StudioConfig;
import net.minecraft.client.render.TextRenderer;
import net.minecraft.client.render.entity.EntityRenderDispatcher;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.entity.Entity;
import net.minecraft.entity.living.player.PlayerEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(EntityRenderer.class)
abstract class NametagTextMixin {
    @Unique private Entity gore$styledName;
    @Shadow protected abstract void renderNameTag(Entity subject, String name, double x, double y, double z, int range);

    @Shadow @Final protected EntityRenderDispatcher dispatcher;
    @Shadow public abstract TextRenderer getTextRenderer();

    /** With the Vulkan engine the whole tag is ready corners, see NameTags. */
    @Inject(method = "renderNameTag(Lnet/minecraft/entity/Entity;Ljava/lang/String;DDDI)V", at = @At("HEAD"), cancellable = true, require = 1)
    private void gore$native(Entity subject, String name, double x, double y, double z, int range, CallbackInfo callback) {
        if (!NameTags.ON) return;
        if (subject.squaredDistanceTo(dispatcher.camera) > range * range) {
            callback.cancel();
            return;
        }
        TextRenderer text = getTextRenderer();
        int up = name.equals("deadmau5") ? -10 : 0;
        if (!NameTags.begin(text, name, up, (float) x, (float) y + subject.height + 0.5f, (float) z, dispatcher.cameraYaw, dispatcher.cameraPitch, gore$customTag(subject))) return;
        if (subject == gore$styledName && GorePeerAppearance.showsBadge(subject)) {
            NameTags.pose();
            GorePeerAppearance.paintBadge(-text.getWidth(name) / 2, up);
            GlStateManager.popMatrix();
        }
        NameTags.end();
        callback.cancel();
    }

    @Unique private boolean gore$customTag(Entity subject){
        return subject!=null && subject==gore$styledName && StudioConfig.Mod.NAMETAGS.enabled;
    }

    @Inject(method="renderNameTag(Lnet/minecraft/entity/Entity;Ljava/lang/String;DDDI)V",
        at=@At(value="INVOKE",target="Lnet/minecraft/client/render/platform/GlStateManager;scalef(FFF)V",shift=At.Shift.AFTER))
    private void gore$pose(Entity subject,String name,double x,double y,double z,int range,CallbackInfo ci){
        if(!gore$customTag(subject))return;
        float factor=NameplateStyle.scale();
        GlStateManager.translatef(0,-NameplateStyle.height(),0);
        GlStateManager.scalef(factor,factor,1);
    }

    // Suppress just the original player backdrop. The new panel is painted with depth testing on.
    @Redirect(method="renderNameTag(Lnet/minecraft/entity/Entity;Ljava/lang/String;DDDI)V",
        at=@At(value="INVOKE",target="Lnet/minecraft/client/render/vertex/BufferBuilder;color(FFFF)Lnet/minecraft/client/render/vertex/BufferBuilder;"),
        require=4,allow=4)
    private BufferBuilder gore$backdrop(BufferBuilder buffer,float red,float green,float blue,float alpha,
            Entity subject,String name,double x,double y,double z,int range){
        return buffer.color(red,green,blue,gore$customTag(subject)?0:alpha);
    }

    // It would be invisible now, so it is not sent at all.
    @Redirect(method="renderNameTag(Lnet/minecraft/entity/Entity;Ljava/lang/String;DDDI)V",
        at=@At(value="INVOKE",target="Lnet/minecraft/client/render/vertex/Tesselator;end()V"),require=1,allow=1)
    private void gore$sendBackdrop(Tesselator batch,Entity subject,String name,double x,double y,double z,int range){
        if(!gore$customTag(subject)){batch.end();return;}
        batch.getBuffer().end();
        batch.getBuffer().clear();
    }

    // The normal player-name route enters this overload only after vanilla's name/range gates.
    // PlayerRenderer sends its score row straight to the lower overload, outside this scope.
    @Redirect(method = "renderNameTag(Lnet/minecraft/entity/Entity;DDDLjava/lang/String;FD)V", require = 1, allow = 1,
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/entity/EntityRenderer;renderNameTag(Lnet/minecraft/entity/Entity;Ljava/lang/String;DDDI)V"))
    private void gore$stylePlayerName(EntityRenderer<?> renderer, Entity subject, String name, double x, double y, double z, int range) {
        Entity previous = gore$styledName;
        boolean style = subject instanceof PlayerEntity
            && !subject.isInvisible() && !subject.isSneaking();
        gore$styledName = style ? subject : null;
        try {
            renderNameTag(subject, name, x, y, z, range);
        } finally {
            gore$styledName = previous;
        }
    }

    @Redirect(method = "renderNameTag(Lnet/minecraft/entity/Entity;Ljava/lang/String;DDDI)V", require = 1, allow = 1,
        at = @At(value = "INVOKE", ordinal = 0, target = "Lnet/minecraft/client/render/TextRenderer;draw(Ljava/lang/String;III)I"))
    private int gore$drawGhostLine(TextRenderer text, String name, int x, int y, int color) {
        // Do not add color or cosmetics to the vanilla pass drawn without depth.
        return gore$drawNameLine(text, name, x, y, color);
    }

    @Redirect(method = "renderNameTag(Lnet/minecraft/entity/Entity;Ljava/lang/String;DDDI)V", require = 1, allow = 1,
        at = @At(value = "INVOKE", ordinal = 1, target = "Lnet/minecraft/client/render/TextRenderer;draw(Ljava/lang/String;III)I"))
    private int gore$drawSolidLine(TextRenderer text, String name, int x, int y, int color,
            Entity subject, String originalName, double tx, double ty, double tz, int range) {
        boolean style = subject == gore$styledName;
        boolean custom=gore$customTag(subject);
        if(custom)NameplateStyle.plate(x,y,text.getWidth(name));
        int result = custom&&NameplateStyle.shadow()?text.drawWithShadow(name,x,y,NameplateStyle.ink())
            :gore$drawNameLine(text,name,x,y,custom?NameplateStyle.ink():color);
        if (style) GorePeerAppearance.drawBadge(subject, x, y);
        return result;
    }

    @Unique private static int gore$drawNameLine(TextRenderer text, String name, int x, int y, int color) {
        return RenderOptions.Feature.NAMETAGS.enabled() ? HudTextBatch.drawName(text, name, x, y, color) : text.draw(name, x, y, color);
    }
}
