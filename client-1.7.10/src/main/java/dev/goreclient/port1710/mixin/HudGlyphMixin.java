package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.studio.StudioConfig.Mod;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

import dev.goreclient.port1710.hud.HudGlyphBatch;
import dev.goreclient.port1710.performance.TextLines;
import net.minecraft.client.render.TextRenderer;
import net.minecraft.client.render.texture.TextureManager;
import net.minecraft.client.resource.Identifier;

@Mixin(TextRenderer.class)
abstract class HudGlyphMixin {
    @Shadow private int[] characterWidths;
    @Shadow @Final private Identifier fontLocation;
    @Shadow @Final private TextureManager textureManager;
    @Shadow private float x,y,r,g,b,a;
    @Shadow private float drawBasicGlyph(int index,boolean italic){throw new AssertionError();}

    @Shadow private float drawUnicodeGlyph(char letter,boolean italic){throw new AssertionError();}
    @Shadow private void drawLayer(String line,boolean shadow){throw new AssertionError();}

    @Redirect(method="drawLayer(Ljava/lang/String;IIIZ)I",at=@At(value="INVOKE",
            target="Lnet/minecraft/client/render/TextRenderer;drawLayer(Ljava/lang/String;Z)V"),require=1,allow=1)
    private void gore1710$batchLine(TextRenderer text,String line,boolean shadow){
        if (TextLines.ON) {
            TextLines.Line kept = TextLines.draw(text, line, shadow, TextLines.color(r, g, b, a), x, y);
            if (kept != null) {
                x += kept.advance;
                int left = kept.left;
                org.lwjgl.opengl.GL11.glColor4f((left & 255) / 255f, (left >> 8 & 255) / 255f, (left >> 16 & 255) / 255f, (left >>> 24) / 255f);
                return;
            }
        }
        if(!HudGlyphBatch.beginLayer(text,line,r,g,b,a)){drawLayer(line,shadow);return;}
        try{drawLayer(line,shadow);}finally{HudGlyphBatch.endLayer();}
    }

    @Redirect(method="drawLayer(Ljava/lang/String;Z)V",at=@At(value="INVOKE",
            target="Lorg/lwjgl/opengl/GL11;glColor4f(FFFF)V",remap=false),require=2,allow=2)
    private void gore1710$codeColor(float red,float green,float blue,float alpha){
        if(HudGlyphBatch.isLayer((TextRenderer)(Object)this))HudGlyphBatch.layerColor(red,green,blue,alpha);
        else org.lwjgl.opengl.GL11.glColor4f(red,green,blue,alpha);
    }

    @Redirect(method="drawGlyph(ICZ)F",at=@At(value="INVOKE",
            target="Lnet/minecraft/client/render/TextRenderer;drawUnicodeGlyph(CZ)F"),require=1,allow=1)
    private float gore1710$otherGlyph(TextRenderer text,char letter,boolean italic){
        if(HudGlyphBatch.isLayer(text))HudGlyphBatch.breakLayer();
        return drawUnicodeGlyph(letter,italic);
    }

    // Use a direct redirect instead of an allocating CallbackInfo for every
    // vanilla glyph. Layout, width, style reset and all non-HUD callers remain stock.
    @Redirect(method="drawGlyph(ICZ)F",at=@At(value="INVOKE",
            target="Lnet/minecraft/client/render/TextRenderer;drawBasicGlyph(IZ)F"),require=1,allow=1)
    private float gore1710$batch(TextRenderer text,int index,boolean italic){
        if(HudGlyphBatch.isLayer(text)){
            if(italic){HudGlyphBatch.breakLayer();return drawBasicGlyph(index,true);}
            HudGlyphBatch.layerGlyph(textureManager,fontLocation,index,characterWidths[index],x,y);
            return characterWidths[index];
        }
        if(italic||!HudGlyphBatch.active(text))return drawBasicGlyph(index,italic);
        int width=characterWidths[index];
        HudGlyphBatch.queue(textureManager,fontLocation,index,width,x,y,r,g,b,a);
        return width;
    }
}
