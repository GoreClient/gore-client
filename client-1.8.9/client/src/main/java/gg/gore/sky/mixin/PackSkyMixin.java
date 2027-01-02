package gg.gore.sky.mixin;

import net.minecraft.client.render.world.WorldRenderer;
import net.minecraft.client.world.ClientWorld;
import gg.gore.sky.PackSky;
import gg.gore.client.studio.StudioConfig.Mod;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.Slice;
import org.lwjgl.opengl.GL11;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(WorldRenderer.class)
abstract class PackSkyMixin {
    @Shadow private ClientWorld world;
    @Unique private boolean gore$packDrew;


    @Inject(method="renderSky(FI)V", at=@At(value="INVOKE",
        target="Lnet/minecraft/client/world/ClientWorld;getRain(F)F"), require=1, allow=1)
    private void gore$packSky(float delta, int pass, CallbackInfo ci) {
        gore$packDrew = PackSky.active() && world!=null && world.dimension.getId()==0
                && PackSky.draw(world,delta,Mod.TIME.enabled);
    }

    // The later opaque vanilla void/dark plane would paint over the six-face pack sky.
    // Preserve existing lower sky draws and state, but suppress color writes while a pack layer is visible.
    @Unique private boolean gore$maskLowerDraw() {
        if (!gore$packDrew || !PackSky.floor()) return false;
        GL11.glPushAttrib(GL11.GL_COLOR_BUFFER_BIT);
        GL11.glColorMask(false, false, false, false);
        return true;
    }

    @Redirect(method="renderSky(FI)V",
        slice=@Slice(from=@At(value="INVOKE", target="Lnet/minecraft/client/world/ClientWorld;getHorizonHeight()D")),
        at=@At(value="INVOKE", target="Lnet/minecraft/client/render/platform/GlStateManager;callList(I)V"), require=2, allow=2)
    private void gore$lowerList(int list) {
        boolean masked = gore$maskLowerDraw();
        try { net.minecraft.client.render.platform.GlStateManager.callList(list); }
        finally { if (masked) GL11.glPopAttrib(); }
    }

    @Redirect(method="renderSky(FI)V",
        slice=@Slice(from=@At(value="INVOKE", target="Lnet/minecraft/client/world/ClientWorld;getHorizonHeight()D")),
        at=@At(value="INVOKE", target="Lnet/minecraft/client/render/vertex/VertexBuffer;draw(I)V"), require=1, allow=1)
    private void gore$lowerBuffer(net.minecraft.client.render.vertex.VertexBuffer buffer, int mode) {
        boolean masked = gore$maskLowerDraw();
        try { buffer.draw(mode); }
        finally { if (masked) GL11.glPopAttrib(); }
    }

    @Redirect(method="renderSky(FI)V",
        slice=@Slice(from=@At(value="INVOKE", target="Lnet/minecraft/client/world/ClientWorld;getHorizonHeight()D")),
        at=@At(value="INVOKE", target="Lnet/minecraft/client/render/vertex/Tesselator;end()V"), require=1, allow=1)
    private void gore$lowerBox(net.minecraft.client.render.vertex.Tesselator tess) {
        boolean masked = gore$maskLowerDraw();
        try { tess.end(); }
        finally { if (masked) GL11.glPopAttrib(); }
    }
}
