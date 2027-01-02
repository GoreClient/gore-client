package gg.gore.client.mixin;

import gg.gore.client.studio.StudioConfig.Mod;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.platform.GlStateManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Only the fog of the distance goes. The game asks for thick fog only there, never in water, lava or blindness. The sky keeps its own. */
@Mixin(GameRenderer.class)
abstract class NoFogMixin {
    @Unique private boolean gore$far;

    @Inject(method="setupFog(IF)V",at=@At("HEAD"),require=1)
    private void gore$start(int mode,float delta,CallbackInfo callback) { gore$far=false; }

    @Inject(method="setupFog(IF)V",at=@At(value="INVOKE",target="Lnet/minecraft/world/dimension/Dimension;isFogThick(II)Z"),require=1,allow=1)
    private void gore$distance(int mode,float delta,CallbackInfo callback) { gore$far=mode>=0; }

    @Inject(method="setupFog(IF)V",at=@At("RETURN"),require=1)
    private void gore$end(int mode,float delta,CallbackInfo callback) {
        if(gore$far&&Mod.NO_FOG.enabled) {
            GlStateManager.fogStart(1.0e6f);
            GlStateManager.fogEnd(1.1e6f);
        }
    }
}
