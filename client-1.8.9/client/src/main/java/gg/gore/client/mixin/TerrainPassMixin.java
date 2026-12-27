package gg.gore.client.mixin;

import gg.gore.client.performance.PipelineTrial;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.block.BlockLayer;
import net.minecraft.client.render.texture.Texture;
import net.minecraft.client.render.world.WorldRenderer;
import net.minecraft.entity.Entity;
import org.lwjgl.opengl.GL11;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
abstract class TerrainPassMixin {
    @Unique private boolean gore$lightSet;
    @Unique private boolean gore$combined;

    @Inject(method="render(IFJ)V",at=@At("HEAD"))
    private void gore$setup(CallbackInfo ci){
        gore$lightSet=false;
        gore$combined=false;
    }

    @Redirect(method="render(IFJ)V",at=@At(value="INVOKE",target=
        "Lnet/minecraft/client/render/world/WorldRenderer;render(Lnet/minecraft/client/render/block/BlockLayer;DILnet/minecraft/entity/Entity;)I"))
    private int gore$layer(WorldRenderer world, BlockLayer layer, double delta, int pass, Entity e){
        if (layer == BlockLayer.SOLID && ((PipelineTrial.mode & 1) != 0
            || gg.gore.client.performance.RenderOptions.Feature.EMPTY_TERRAIN.enabled())) {
            gore$combined = gg.gore.client.performance.CeleritasPasses.hasCombinedCutout(world);
        }
        if(gore$combined && (layer==BlockLayer.CUTOUT || layer==BlockLayer.CUTOUT_MIPPED)) return 1;
        if ((gg.gore.client.performance.TerrainArrayTrial.ENABLED || gg.gore.client.performance.TerrainShortIndexTrial.ENABLED
            || gg.gore.client.performance.StableTerrainCommands.ENABLED)
            && layer == BlockLayer.SOLID) {
            gg.gore.client.performance.TerrainArrayTrial.opaqueTerrain = true;
            try {
                return world.render(layer, delta, pass, e);
            } finally {
                gg.gore.client.performance.TerrainArrayTrial.opaqueTerrain = false;
            }
        }
        return world.render(layer,delta,pass,e);
    }

    @Redirect(method="render(IFJ)V",at=@At(value="INVOKE",ordinal=0,target="Lnet/minecraft/client/render/texture/Texture;pushFilter(ZZ)V"))
    private void gore$filter(Texture texture, boolean blur, boolean mipmap){
        if(!gore$combined) texture.pushFilter(blur,mipmap);
    }
    @Redirect(method="render(IFJ)V",at=@At(value="INVOKE",ordinal=0,target="Lnet/minecraft/client/render/texture/Texture;popFilter()V"))
    private void gore$restore(Texture texture){
        if(!gore$combined)texture.popFilter();
    }

    @Redirect(method="enableLightMap()V",at=@At(value="INVOKE",target="Lorg/lwjgl/opengl/GL11;glTexParameteri(III)V",remap=false))
    private void gore$filterLight(int target,int key,int value) {
        if(!gore$lightSet || ((PipelineTrial.mode&2)==0
            && !gg.gore.client.performance.RenderOptions.Feature.LIGHTMAP_STATE.enabled())) GL11.glTexParameteri(target,key,value);
        if(key==GL11.GL_TEXTURE_WRAP_T) gore$lightSet=true;
    }
}
