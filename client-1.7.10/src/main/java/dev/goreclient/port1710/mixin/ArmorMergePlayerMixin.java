package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.performance.ArmorMerge;
import net.minecraft.client.render.entity.PlayerRenderer;
import net.minecraft.client.resource.Identifier;
import org.lwjgl.opengl.GL11;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Tells ArmorMerge which picture and colour a piece has. */
@Mixin(PlayerRenderer.class)
abstract class ArmorMergePlayerMixin {
    @ModifyArg(method = {"bindTexture(Lnet/minecraft/client/entity/living/player/ClientPlayerEntity;IF)I", "renderArmorPiece(Lnet/minecraft/client/entity/living/player/ClientPlayerEntity;IF)V"}, at = @At(value = "INVOKE", target =
        "Lnet/minecraft/client/render/entity/PlayerRenderer;bindTexture(Lnet/minecraft/client/resource/Identifier;)V"), require = 2, allow = 2)
    private Identifier gore1710$picture(Identifier id) {
        ArmorMerge.picture(id);
        return id;
    }

    @Redirect(method = {"bindTexture(Lnet/minecraft/client/entity/living/player/ClientPlayerEntity;IF)I", "renderArmorPiece(Lnet/minecraft/client/entity/living/player/ClientPlayerEntity;IF)V"}, at = @At(value = "INVOKE", target =
        "Lorg/lwjgl/opengl/GL11;glColor3f(FFF)V", remap = false), require = 3, allow = 3)
    private void gore1710$color(float r, float g, float b) {
        ArmorMerge.color(r, g, b, 1f);
        GL11.glColor3f(r, g, b);
    }
}
