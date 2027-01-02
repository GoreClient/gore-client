package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.hud.HudOverlay;
import dev.goreclient.port1710.studio.Crosshairs;
import dev.goreclient.port1710.studio.StudioConfig.Mod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GameGui;
import org.lwjgl.opengl.GL11;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameGui.class)
abstract class GameHud {
    @Shadow @Final private Minecraft minecraft;
    @Unique private final HudOverlay gore1710$overlay=new HudOverlay();

    // Vanilla draws the hotbar and selected slot first. The next (16x16, UV 0,0)
    // quad sits between the invert and regular blend calls. Preserve its gates.
    @Redirect(method="render(FZII)V", at=@At(value="INVOKE",
        target="Lnet/minecraft/client/gui/GameGui;drawTexture(IIIIII)V",ordinal=2),require=1,allow=1)
    private void gore1710$reticle(GameGui gui,int x,int y,int u,int v,int w,int h) {
        if(dev.goreclient.port1710.clips.Replay.hides(dev.goreclient.port1710.clips.Project.CROSSHAIR))return;
        if(!Mod.CROSSHAIR.enabled || u!=0 || v!=0 || w!=16 || h!=16) {
            gui.drawTexture(x,y,u,v,w,h);
            return;
        }
        Crosshairs.gameplay(minecraft,x+7,y+7);
    }
    @Inject(method="render(FZII)V",at=@At("RETURN"))
    private void gore1710$widgets(float delta,boolean mouse,int mx,int my,CallbackInfo ci){
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT|GL11.GL_COLOR_BUFFER_BIT|GL11.GL_CURRENT_BIT|GL11.GL_TEXTURE_BIT|GL11.GL_DEPTH_BUFFER_BIT);
        try {
            gore1710$overlay.render(minecraft,minecraft.textRenderer,delta);
            dev.goreclient.port1710.party.Pings.hud(minecraft,minecraft.textRenderer);
        }
        finally {GL11.glPopAttrib();}
    }
}
