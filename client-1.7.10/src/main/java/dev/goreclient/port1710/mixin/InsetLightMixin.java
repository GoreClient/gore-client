package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.studio.StudioConfig.Mod;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

import dev.goreclient.port1710.studio.InsetLight;
import net.minecraft.client.Minecraft;
import net.minecraft.client.render.block.BlockRenderer;
import net.minecraft.client.render.texture.Sprite;
import net.minecraft.client.render.vertex.Tesselator;
import net.minecraft.block.Block;
import net.minecraft.world.WorldView;

/**
 * Extend the stock partial-block algorithm only. Never replace the adjacent
 * corner selection, directional tint, grass overlay or packed light convention.
 * For an inset face ask a second, private renderer for the same plane moved
 * to its unit-cell boundary. It returns before emitting ANY geometry.
 */
@Mixin(BlockRenderer.class)
abstract class InsetLightMixin implements InsetLight.Probe {
    @Shadow public WorldView world;
    @Shadow @Final private Minecraft minecraft;
    @Shadow private Sprite forcedSprite;
    @Shadow private boolean ambientOcclusion;
    @Shadow private double minX, minY, minZ, maxX, maxY, maxZ;
    @Shadow private float vertex1R, vertex1G, vertex1B;
    @Shadow private float vertex2R, vertex2G, vertex2B;
    @Shadow private float vertex3R, vertex3G, vertex3B;
    @Shadow private float vertex4R, vertex4G, vertex4B;
    @Shadow private int vertex1Brightness, vertex2Brightness, vertex3Brightness, vertex4Brightness;

    @Unique private InsetLight.Probe gore1710$helper;
    @Unique private InsetLight gore1710$scratch;
    @Unique private InsetLight gore1710$probe;

    @Override
    public void gore1710$sample(InsetLight target, WorldView source, Sprite sprite,
                                Block block, int x, int y, int z, float r, float g, float b,
                                double x0, double y0, double z0, double x1, double y1, double z1) {
        int face=target.face;
        minX=face==4?0:x0; minY=face==0?0:y0; minZ=face==2?0:z0;
        maxX=face==5?1:x1; maxY=face==1?1:y1; maxZ=face==3?1:z1;
        world=source;
        forcedSprite=sprite;
        gore1710$probe=target;
        try {
            ((BlockRenderer)(Object)this).tesselateWithMaxAmbientOcclusion(block,x,y,z,r,g,b);
        } finally {
            gore1710$probe=null;
            ambientOcclusion=false;
            forcedSprite=null;
            world=null;
        }
    }

    // A no-arg BlockRenderer starts with renderFaceAlways=false. Only the
    // helper masks faces; normal world visibility and modded block rules stand.
    @Redirect(method="tesselateWithMaxAmbientOcclusion(Lnet/minecraft/block/Block;IIIFFF)Z",at=@At(value="INVOKE",
            target="Lnet/minecraft/block/Block;shouldRenderFace(Lnet/minecraft/world/WorldView;IIII)Z"),require=6,allow=6)
    private boolean gore1710$visible(Block block, WorldView source,int x,int y,int z,int face) {
        InsetLight probe=gore1710$probe;
        return probe==null ? block.shouldRenderFace(source,x,y,z,face) : face==probe.face;
    }

    @Redirect(method="tesselateWithMaxAmbientOcclusion(Lnet/minecraft/block/Block;IIIFFF)Z",at=@At(value="INVOKE",
            target="Lnet/minecraft/client/render/vertex/Tesselator;brightness(I)V"),require=1,allow=1)
    private void gore1710$initialLight(Tesselator batch, int value) {
        if (gore1710$probe==null) batch.brightness(value);
    }

    @Unique
    private void gore1710$interpolate(int face, Block block, int x,int y,int z, float r,float g,float b,
                                       CallbackInfoReturnable<Boolean> result) {
        InsetLight probe=gore1710$probe;
        if (probe!=null) {
            if (probe.face==face) {
                probe.color[0]=vertex1R;
                probe.color[1]=vertex1G;
                probe.color[2]=vertex1B;
                probe.color[3]=vertex2R;
                probe.color[4]=vertex2G;
                probe.color[5]=vertex2B;
                probe.color[6]=vertex3R;
                probe.color[7]=vertex3G;
                probe.color[8]=vertex3B;
                probe.color[9]=vertex4R;
                probe.color[10]=vertex4G;
                probe.color[11]=vertex4B;
                probe.light[0]=vertex1Brightness;
                probe.light[1]=vertex2Brightness;
                probe.light[2]=vertex3Brightness;
                probe.light[3]=vertex4Brightness;
                probe.captured=true;
            }
            result.setReturnValue(true);
            return;
        }
        if (!Mod.ENHANCED_AO.enabled || minecraft==null || minecraft.options==null ||
                minecraft.options.ambientOcclusion!=2 || world==null) return;
        float weight=InsetLight.weight(face,minX,minY,minZ,maxX,maxY,maxZ);
        if (weight==0) return;
        if (gore1710$helper==null) {
            gore1710$helper=(InsetLight.Probe)(Object)new BlockRenderer();
            gore1710$scratch=new InsetLight();
        }
        InsetLight sample=gore1710$scratch;
        sample.face=face;
        sample.captured=false;
        gore1710$helper.gore1710$sample(sample,world,forcedSprite,block,x,y,z,r,g,b,
                minX,minY,minZ,maxX,maxY,maxZ);
        if (!sample.captured) return;
        vertex1R=InsetLight.blend(vertex1R,sample.color[0],weight);
        vertex1G=InsetLight.blend(vertex1G,sample.color[1],weight);
        vertex1B=InsetLight.blend(vertex1B,sample.color[2],weight);
        vertex2R=InsetLight.blend(vertex2R,sample.color[3],weight);
        vertex2G=InsetLight.blend(vertex2G,sample.color[4],weight);
        vertex2B=InsetLight.blend(vertex2B,sample.color[5],weight);
        vertex3R=InsetLight.blend(vertex3R,sample.color[6],weight);
        vertex3G=InsetLight.blend(vertex3G,sample.color[7],weight);
        vertex3B=InsetLight.blend(vertex3B,sample.color[8],weight);
        vertex4R=InsetLight.blend(vertex4R,sample.color[9],weight);
        vertex4G=InsetLight.blend(vertex4G,sample.color[10],weight);
        vertex4B=InsetLight.blend(vertex4B,sample.color[11],weight);
        vertex1Brightness=InsetLight.blendLight(vertex1Brightness,sample.light[0],weight);
        vertex2Brightness=InsetLight.blendLight(vertex2Brightness,sample.light[1],weight);
        vertex3Brightness=InsetLight.blendLight(vertex3Brightness,sample.light[2],weight);
        vertex4Brightness=InsetLight.blendLight(vertex4Brightness,sample.light[3],weight);
    }

    @Inject(method="tesselateWithMaxAmbientOcclusion(Lnet/minecraft/block/Block;IIIFFF)Z",at=@At(value="INVOKE",ordinal=0,
            target="Lnet/minecraft/client/render/block/BlockRenderer;tesselateBottomFace(Lnet/minecraft/block/Block;DDDLnet/minecraft/client/render/texture/Sprite;)V"),
            cancellable=true,require=1,allow=1)
    private void gore1710$bottom(Block block, int x,int y,int z,float r,float g,float b,CallbackInfoReturnable<Boolean> result) {
        gore1710$interpolate(0,block,x,y,z,r,g,b,result);
    }

    @Inject(method="tesselateWithMaxAmbientOcclusion(Lnet/minecraft/block/Block;IIIFFF)Z",at=@At(value="INVOKE",ordinal=0,
            target="Lnet/minecraft/client/render/block/BlockRenderer;tesselateTopFace(Lnet/minecraft/block/Block;DDDLnet/minecraft/client/render/texture/Sprite;)V"),
            cancellable=true,require=1,allow=1)
    private void gore1710$top(Block block, int x,int y,int z,float r,float g,float b,CallbackInfoReturnable<Boolean> result) {
        gore1710$interpolate(1,block,x,y,z,r,g,b,result);
    }

    @Inject(method="tesselateWithMaxAmbientOcclusion(Lnet/minecraft/block/Block;IIIFFF)Z",at=@At(value="INVOKE",ordinal=0,
            target="Lnet/minecraft/client/render/block/BlockRenderer;tesselateNorthFace(Lnet/minecraft/block/Block;DDDLnet/minecraft/client/render/texture/Sprite;)V"),
            cancellable=true,require=1,allow=1)
    private void gore1710$north(Block block, int x,int y,int z,float r,float g,float b,CallbackInfoReturnable<Boolean> result) {
        gore1710$interpolate(2,block,x,y,z,r,g,b,result);
    }

    @Inject(method="tesselateWithMaxAmbientOcclusion(Lnet/minecraft/block/Block;IIIFFF)Z",at=@At(value="INVOKE",ordinal=0,
            target="Lnet/minecraft/client/render/block/BlockRenderer;tesselateSouthFace(Lnet/minecraft/block/Block;DDDLnet/minecraft/client/render/texture/Sprite;)V"),
            cancellable=true,require=1,allow=1)
    private void gore1710$south(Block block, int x,int y,int z,float r,float g,float b,CallbackInfoReturnable<Boolean> result) {
        gore1710$interpolate(3,block,x,y,z,r,g,b,result);
    }

    @Inject(method="tesselateWithMaxAmbientOcclusion(Lnet/minecraft/block/Block;IIIFFF)Z",at=@At(value="INVOKE",ordinal=0,
            target="Lnet/minecraft/client/render/block/BlockRenderer;tesselateWestFace(Lnet/minecraft/block/Block;DDDLnet/minecraft/client/render/texture/Sprite;)V"),
            cancellable=true,require=1,allow=1)
    private void gore1710$west(Block block, int x,int y,int z,float r,float g,float b,CallbackInfoReturnable<Boolean> result) {
        gore1710$interpolate(4,block,x,y,z,r,g,b,result);
    }

    @Inject(method="tesselateWithMaxAmbientOcclusion(Lnet/minecraft/block/Block;IIIFFF)Z",at=@At(value="INVOKE",ordinal=0,
            target="Lnet/minecraft/client/render/block/BlockRenderer;tesselateEastFace(Lnet/minecraft/block/Block;DDDLnet/minecraft/client/render/texture/Sprite;)V"),
            cancellable=true,require=1,allow=1)
    private void gore1710$east(Block block, int x,int y,int z,float r,float g,float b,CallbackInfoReturnable<Boolean> result) {
        gore1710$interpolate(5,block,x,y,z,r,g,b,result);
    }
}
