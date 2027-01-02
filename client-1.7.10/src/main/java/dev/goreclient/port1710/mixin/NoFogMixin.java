package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.studio.StudioConfig.Mod;
import net.minecraft.client.render.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Only the fog of the distance goes. The game asks for thick fog only there, never in water, lava or blindness. The sky keeps its own. */
@Mixin(GameRenderer.class)
abstract class NoFogMixin {
    @Unique private boolean gore1710$far;

    @Inject(method="setupFog(IF)V",at=@At("HEAD"),require=1)
    private void gore1710$start(int mode,float delta,CallbackInfo callback) { gore1710$far=false; }

    @Inject(method="setupFog(IF)V",at=@At(value="INVOKE",target="Lnet/minecraft/world/dimension/Dimension;isFogThick(II)Z"),require=1,allow=1)
    private void gore1710$distance(int mode,float delta,CallbackInfo callback) { gore1710$far=mode>=0; }

    @Inject(method="setupFog(IF)V",at=@At("RETURN"),require=1)
    private void gore1710$end(int mode,float delta,CallbackInfo callback) {
        if(gore1710$far&&Mod.NO_FOG.enabled) {
            org.lwjgl.opengl.GL11.glFogf(org.lwjgl.opengl.GL11.GL_FOG_START,1.0e6f);
            org.lwjgl.opengl.GL11.glFogf(org.lwjgl.opengl.GL11.GL_FOG_END,1.1e6f);
        }
    }
}
