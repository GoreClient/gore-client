package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.studio.StudioConfig.Mod;
import dev.goreclient.port1710.studio.VanillaHudLayout;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GameGui;
import net.minecraft.client.render.TextRenderer;
import net.minecraft.client.render.Window;
import org.lwjgl.opengl.GL11;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** This version draws every bar inline in one method, so each quad and text call is placed on its own. */
@Mixin(GameGui.class)
abstract class VanillaHudPosition {
    @Shadow @Final private Minecraft minecraft;
    @Shadow private void renderStatusBars(int width,int height){throw new AssertionError();}
    @Shadow private void renderBossBars(){throw new AssertionError();}
    @Shadow private void renderInventorySlot(int slot,int x,int y,float delta){throw new AssertionError();}
    @Unique private Window gore1710$window;

    @Inject(method="render(FZII)V", at=@At("HEAD"), require=1)
    private void gore1710$layoutFrame(float delta,boolean mouse,int mx,int my,CallbackInfo ci){
        gore1710$window=Mod.VANILLA_HUD.enabled?new Window(minecraft,minecraft.width,minecraft.height):null;
    }

    @Unique private boolean gore1710$begin(int group){
        return gore1710$window!=null&&VanillaHudLayout.begin(group,gore1710$window);
    }

    @Unique private void gore1710$quad(int group,GameGui gui,int x,int y,int u,int v,int width,int height){
        if(!VanillaHudLayout.visible(group))return;
        boolean changed=gore1710$begin(group);
        try{gui.drawTexture(x,y,u,v,width,height);}finally{VanillaHudLayout.end(changed);}
    }

    @Redirect(method="render(FZII)V", at=@At(value="INVOKE",
        target="Lnet/minecraft/client/gui/GameGui;renderStatusBars(II)V"), require=1,allow=1)
    private void gore1710$statusPosition(GameGui gui,int width,int height){
        if(!VanillaHudLayout.visible(VanillaHudLayout.STATUS))return;
        boolean changed=gore1710$begin(VanillaHudLayout.STATUS);
        dev.goreclient.port1710.studio.SaturationBar.begin();
        try{
            renderStatusBars(width,height);
            // Saturation goes on top, in the place and size the drumsticks have.
            if(Mod.HUNGER_SATURATION.enabled){
                boolean food=gore1710$begin(VanillaHudLayout.FOOD);
                try{dev.goreclient.port1710.studio.SaturationBar.draw(minecraft);}finally{VanillaHudLayout.end(food);}
            }
        }finally{VanillaHudLayout.end(changed);}
    }

    // Hearts, armor, food, air and mount hearts share this call. The sheet position tells them apart.
    @Redirect(method="renderStatusBars(II)V", at=@At(value="INVOKE",
        target="Lnet/minecraft/client/gui/GameGui;drawTexture(IIIIII)V"), require=20,allow=24)
    private void gore1710$statusIcon(GameGui gui,int x,int y,int u,int v,int width,int height){
        int group=gore1710$window==null?-1:VanillaHudLayout.statusKind(u,v,width,height);
        if(group<0){dev.goreclient.port1710.studio.SaturationBar.icon(x,y,u,v);gui.drawTexture(x,y,u,v,width,height);return;}
        if(!VanillaHudLayout.visible(group))return;
        x=VanillaHudLayout.iconX(group,x,gore1710$window);
        dev.goreclient.port1710.studio.SaturationBar.icon(x,y,u,v);
        boolean changed=VanillaHudLayout.custom(group)&&gore1710$begin(group);
        try{gui.drawTexture(x,y,u,v,width,height);}finally{VanillaHudLayout.end(changed);}
    }

    @Redirect(method="render(FZII)V", at=@At(value="INVOKE",
        target="Lnet/minecraft/client/gui/GameGui;renderBossBars()V"), require=1,allow=1)
    private void gore1710$bossPosition(GameGui gui){
        // Keep the vanilla boss timeout ticking even while the bar is hidden.
        boolean hidden=!VanillaHudLayout.visible(VanillaHudLayout.BOSS);
        boolean changed=hidden||gore1710$begin(VanillaHudLayout.BOSS);
        if(hidden){
            GL11.glPushMatrix();
            GL11.glTranslatef(0,-8192,0);
        }
        try{renderBossBars();}finally{VanillaHudLayout.end(changed);}
    }

    @Redirect(method="render(FZII)V", at=@At(value="INVOKE",
        target="Lnet/minecraft/client/gui/GameGui;renderInventorySlot(IIIF)V"), require=1,allow=1)
    private void gore1710$hotbarSlot(GameGui gui,int slot,int x,int y,float delta){
        if(!VanillaHudLayout.visible(VanillaHudLayout.HOTBAR))return;
        boolean changed=gore1710$begin(VanillaHudLayout.HOTBAR);
        try{renderInventorySlot(slot,x,y,delta);}finally{VanillaHudLayout.end(changed);}
    }

    // Quads 0 and 1 are the hotbar plate and the selected slot. Quad 2 is the crosshair, see GameHud.
    @Redirect(method="render(FZII)V", at=@At(value="INVOKE",
        target="Lnet/minecraft/client/gui/GameGui;drawTexture(IIIIII)V",ordinal=0), require=1,allow=1)
    private void gore1710$hotbarPlate(GameGui gui,int x,int y,int u,int v,int width,int height){
        gore1710$quad(VanillaHudLayout.HOTBAR,gui,x,y,u,v,width,height);
    }
    @Redirect(method="render(FZII)V", at=@At(value="INVOKE",
        target="Lnet/minecraft/client/gui/GameGui;drawTexture(IIIIII)V",ordinal=1), require=1,allow=1)
    private void gore1710$hotbarSelection(GameGui gui,int x,int y,int u,int v,int width,int height){
        gore1710$quad(VanillaHudLayout.HOTBAR,gui,x,y,u,v,width,height);
    }

    // Quads 3 to 6 are the horse jump bar and the XP bar, empty and filled.
    @Redirect(method="render(FZII)V", at=@At(value="INVOKE",
        target="Lnet/minecraft/client/gui/GameGui;drawTexture(IIIIII)V",ordinal=3), require=1,allow=1)
    private void gore1710$jumpEmpty(GameGui gui,int x,int y,int u,int v,int width,int height){
        gore1710$quad(VanillaHudLayout.XP,gui,x,y,u,v,width,height);
    }
    @Redirect(method="render(FZII)V", at=@At(value="INVOKE",
        target="Lnet/minecraft/client/gui/GameGui;drawTexture(IIIIII)V",ordinal=4), require=1,allow=1)
    private void gore1710$jumpFilled(GameGui gui,int x,int y,int u,int v,int width,int height){
        gore1710$quad(VanillaHudLayout.XP,gui,x,y,u,v,width,height);
    }
    @Redirect(method="render(FZII)V", at=@At(value="INVOKE",
        target="Lnet/minecraft/client/gui/GameGui;drawTexture(IIIIII)V",ordinal=5), require=1,allow=1)
    private void gore1710$xpEmpty(GameGui gui,int x,int y,int u,int v,int width,int height){
        gore1710$quad(VanillaHudLayout.XP,gui,x,y,u,v,width,height);
    }
    @Redirect(method="render(FZII)V", at=@At(value="INVOKE",
        target="Lnet/minecraft/client/gui/GameGui;drawTexture(IIIIII)V",ordinal=6), require=1,allow=1)
    private void gore1710$xpFilled(GameGui gui,int x,int y,int u,int v,int width,int height){
        gore1710$quad(VanillaHudLayout.XP,gui,x,y,u,v,width,height);
    }

    // The level number is four black copies and one green one. The sixth plain text call is the action message.
    @Redirect(method="render(FZII)V", slice=@Slice(to=@At(value="CONSTANT",args="stringValue=toolHighlight")),
        at=@At(value="INVOKE",target="Lnet/minecraft/client/render/TextRenderer;draw(Ljava/lang/String;III)I"), require=5,allow=5)
    private int gore1710$level(TextRenderer text,String level,int x,int y,int color){
        if(!VanillaHudLayout.visible(VanillaHudLayout.XP))return x;
        boolean changed=gore1710$begin(VanillaHudLayout.XP);
        try{return text.draw(level,x,y,color);}finally{VanillaHudLayout.end(changed);}
    }

    @Redirect(method="render(FZII)V", at=@At(value="INVOKE",ordinal=0,
        target="Lnet/minecraft/client/render/TextRenderer;drawWithShadow(Ljava/lang/String;III)I"), require=1,allow=1)
    private int gore1710$itemName(TextRenderer text,String name,int x,int y,int color){
        if(!VanillaHudLayout.visible(VanillaHudLayout.NAME))return x;
        boolean changed=gore1710$begin(VanillaHudLayout.NAME);
        try{return text.drawWithShadow(name,x,y,color);}finally{VanillaHudLayout.end(changed);}
    }

    // The action text is the first translation, inside vanilla's own push and pop. The next one belongs to chat.
    @Redirect(method="render(FZII)V", at=@At(value="INVOKE",
        target="Lorg/lwjgl/opengl/GL11;glTranslatef(FFF)V",ordinal=0,remap=false), require=1,allow=1)
    private void gore1710$actionPosition(float x,float y,float z){
        Mod m=Mod.VANILLA_HUD;
        if(!m.enabled){GL11.glTranslatef(x,VanillaHudLayout.visible(VanillaHudLayout.ACTION)?y:-8192,z);return;}
        int i=VanillaHudLayout.ACTION*VanillaHudLayout.STRIDE;
        GL11.glTranslatef(x+m.get(i+1),VanillaHudLayout.visible(VanillaHudLayout.ACTION)?y+m.get(i+2):-8192,z);
        float scale=m.get(i+3)/100f;
        if(scale!=1f)GL11.glScalef(scale,scale,1f);
    }
}
