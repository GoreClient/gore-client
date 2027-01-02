package gg.gore.client.mixin;
import gg.gore.client.studio.StudioColors;
import gg.gore.client.studio.StudioInput;
import gg.gore.client.studio.VanillaHudLayout;
import org.spongepowered.asm.mixin.gen.Invoker;
import gg.gore.client.studio.StudioConfig.Mod;
import net.minecraft.client.gui.GameGui;
import net.minecraft.client.gui.overlay.PlayerTabOverlay;
import net.minecraft.client.render.TextRenderer;
import net.minecraft.client.render.Window;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.scoreboard.Scoreboard;
import net.minecraft.scoreboard.ScoreboardObjective;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameGui.class)
abstract class StudioHudTransformMixin {
    @Invoker("renderBossBars")
    protected abstract void gore$drawBoss();

    @Redirect(method="render(F)V",at=@At(value="INVOKE",
        target="Lnet/minecraft/client/gui/GameGui;renderBossBars()V"))
    private void gore$placeBoss(GameGui gui){
        if(!Mod.VANILLA_HUD.enabled&&VanillaHudLayout.visible(VanillaHudLayout.BOSS)){gore$drawBoss();return;}
        // Keep the vanilla boss timeout ticking even while the bar is hidden.
        boolean hidden=!VanillaHudLayout.visible(VanillaHudLayout.BOSS);
        boolean pushed=hidden||VanillaHudLayout.begin(VanillaHudLayout.BOSS,
            new Window(net.minecraft.client.Minecraft.getInstance()));
        if(hidden){
            GlStateManager.pushMatrix();
            GlStateManager.translatef(0,-8192,0);
        }
        try{gore$drawBoss();}finally{VanillaHudLayout.end(pushed);}
    }

    // Vanilla renders the action message and the title inline in separate
    // matrix scopes. Leave chat and unrelated translation calls untouched.
    @Redirect(method="render(F)V",at=@At(value="INVOKE",
        target="Lnet/minecraft/client/render/platform/GlStateManager;translatef(FFF)V"),require=0)
    private void gore$placeText(float x,float y,float z){
        if((Mod.VANILLA_HUD.enabled||gg.gore.client.clips.Replay.active())&&z==0&&x>0){
            Window window=new Window(net.minecraft.client.Minecraft.getInstance());
            if(x==window.getWidth()/2){
                int group=y==window.getHeight()-68?VanillaHudLayout.ACTION:
                    y==window.getHeight()/2?VanillaHudLayout.TITLE:-1;
                if(group>=0){
                    if(!Mod.VANILLA_HUD.enabled){GlStateManager.translatef(x,VanillaHudLayout.visible(group)?y:-8192,z);return;}
                    int i=group*VanillaHudLayout.STRIDE;
                    float scale=Mod.VANILLA_HUD.get(i+3)/100f;
                    GlStateManager.translatef(x+Mod.VANILLA_HUD.get(i+1),
                        VanillaHudLayout.visible(group)?y+Mod.VANILLA_HUD.get(i+2):-8192,z);
                    GlStateManager.scalef(scale,scale,1);
                    return;
                }
            }
        }
        GlStateManager.translatef(x,y,z);
    }


    @Invoker("renderHotbar")
    protected abstract void gore$drawHotbar(Window window, float delta);

    @Redirect(method="render(F)V",at=@At(value="INVOKE",
        target="Lnet/minecraft/client/gui/GameGui;renderHotbar(Lnet/minecraft/client/render/Window;F)V"))
    private void gore$placeHotbar(GameGui gui,Window window,float delta){
        if(!VanillaHudLayout.visible(VanillaHudLayout.HOTBAR))return;
        boolean pushed=VanillaHudLayout.begin(VanillaHudLayout.HOTBAR,window);
        try{gore$drawHotbar(window,delta);}
        finally{VanillaHudLayout.end(pushed);}
    }

    @Invoker("renderXpBar")
    protected abstract void gore$drawXpBar(Window window, int left);

    @Redirect(method="render(F)V",at=@At(value="INVOKE",
        target="Lnet/minecraft/client/gui/GameGui;renderXpBar(Lnet/minecraft/client/render/Window;I)V"))
    private void gore$placeXpBar(GameGui gui,Window window,int left){
        if(!VanillaHudLayout.visible(VanillaHudLayout.XP))return;
        boolean pushed=VanillaHudLayout.begin(VanillaHudLayout.XP,window);
        try{gore$drawXpBar(window,left);}
        finally{VanillaHudLayout.end(pushed);}
    }

    @Invoker("renderJumpBar")
    protected abstract void gore$drawJumpBar(Window window, int left);

    @Redirect(method="render(F)V",at=@At(value="INVOKE",
        target="Lnet/minecraft/client/gui/GameGui;renderJumpBar(Lnet/minecraft/client/render/Window;I)V"))
    private void gore$placeJumpBar(GameGui gui,Window window,int left){
        if(!VanillaHudLayout.visible(VanillaHudLayout.XP))return;
        boolean pushed=VanillaHudLayout.begin(VanillaHudLayout.XP,window);
        try{gore$drawJumpBar(window,left);}
        finally{VanillaHudLayout.end(pushed);}
    }

    @Invoker("renderMainHandMessage")
    protected abstract void gore$drawMainHandMessage(Window window);

    @Redirect(method="render(F)V",at=@At(value="INVOKE",
        target="Lnet/minecraft/client/gui/GameGui;renderMainHandMessage(Lnet/minecraft/client/render/Window;)V"))
    private void gore$placeMainHandMessage(GameGui gui,Window window){
        if(!VanillaHudLayout.visible(VanillaHudLayout.NAME))return;
        boolean pushed=VanillaHudLayout.begin(VanillaHudLayout.NAME,window);
        try{gore$drawMainHandMessage(window);}
        finally{VanillaHudLayout.end(pushed);}
    }

    @Inject(method="renderPumpkinOverlay",at=@At("HEAD"),cancellable=true)
    private void gore$pumpkin(CallbackInfo ci){
        if(Mod.OVERLAYS.enabled&&Mod.OVERLAYS.get(6)==0)ci.cancel();
    }

    @Inject(method="renderNauseaOverlay",at=@At("HEAD"),cancellable=true)
    private void gore$portal(CallbackInfo ci){
        if(Mod.OVERLAYS.enabled&&Mod.OVERLAYS.get(7)==0)ci.cancel();
    }

    // Gate the HUD call itself. The off path still runs vanilla's blend reset.
    // Neither the global graphics mode nor Velox's texture optimisation changes.
    @Redirect(method="render(F)V", at=@At(value="INVOKE",
        target="Lnet/minecraft/client/Minecraft;isFancyGraphicsEnabled()Z"), require=1, allow=1)
    private boolean gore$showVignette() {
        return Mod.VIGNETTE.enabled;
    }

    @ModifyArg(method="render(F)V", at=@At(value="INVOKE",
        target="Lnet/minecraft/client/gui/GameGui;renderVignette(FLnet/minecraft/client/render/Window;)V"),
        index=0, require=1, allow=1)
    private float gore$vignetteLight(float brightness) {
        // Vanilla uses 1 - brightness, smooths it and applies world-border warnings.
        return Math.min(brightness, 1.0F - Mod.VIGNETTE.get(0) * 0.01F);
    }

    // Gate the call, not the method body; the existing transform owns a balanced push/pop.
    @Invoker("renderScoreboardObjective")
    protected abstract void gore$drawScoreboard(ScoreboardObjective objective,Window window);

    @Redirect(method="render(F)V",at=@At(value="INVOKE",
        target="Lnet/minecraft/client/gui/GameGui;renderScoreboardObjective(Lnet/minecraft/scoreboard/ScoreboardObjective;Lnet/minecraft/client/render/Window;)V"),
        require=1,allow=1)
    private void gore$showScoreboard(GameGui gui,ScoreboardObjective objective,Window window){
        if(StudioInput.showScoreboardHud())gore$drawScoreboard(objective,window);
    }

    @Inject(method="renderScoreboardObjective",at=@At("HEAD"))
    private void gore$boardStart(ScoreboardObjective objective,Window window,CallbackInfo ci){
        if(!Mod.BOARD.enabled)return;
        float scale=Mod.BOARD.get(0)/100f;
        GlStateManager.pushMatrix();
        GlStateManager.translatef(window.getWidth()*(1-scale)+Mod.BOARD.get(1),window.getHeight()*(1-scale)*.5f+Mod.BOARD.get(2),0);
        GlStateManager.scalef(scale,scale,1);
    }
    @Inject(method="renderScoreboardObjective",at=@At("RETURN"))
    private void gore$boardEnd(ScoreboardObjective objective,Window window,CallbackInfo ci){
        if(Mod.BOARD.enabled)GlStateManager.popMatrix();
    }
    @ModifyArg(method="renderScoreboardObjective",at=@At(value="INVOKE",ordinal=0,
        target="Lnet/minecraft/client/gui/GameGui;fill(IIIII)V"),index=4)
    private int gore$boardRowTint(int color){
        return gore$boardTint(color,false);
    }
    @ModifyArg(method="renderScoreboardObjective",at=@At(value="INVOKE",ordinal=1,
        target="Lnet/minecraft/client/gui/GameGui;fill(IIIII)V"),index=4)
    private int gore$boardTitleTint(int color){
        return gore$boardTint(color,true);
    }
    @ModifyArg(method="renderScoreboardObjective",at=@At(value="INVOKE",ordinal=2,
        target="Lnet/minecraft/client/gui/GameGui;fill(IIIII)V"),index=4)
    private int gore$boardTitleDividerTint(int color){
        return gore$boardTint(color,true);
    }

    @Unique private int gore$boardTint(int color,boolean title){
        if(!Mod.BOARD.enabled)return color;
        if(title&&Mod.BOARD.get(6)==0)return 0;
        return Math.min(255,(color>>>24)*Mod.BOARD.get(3)/32)<<24|(StudioColors.argb(Mod.BOARD.get(5))&0xffffff);
    }

    @Redirect(method="renderScoreboardObjective",at=@At(value="INVOKE",ordinal=0,
        target="Lnet/minecraft/client/render/TextRenderer;draw(Ljava/lang/String;III)I"))
    private int gore$boardName(TextRenderer text,String name,int x,int y,int color){
        return gore$boardText(text,name,x,y,color);
    }
    @Redirect(method="renderScoreboardObjective",at=@At(value="INVOKE",ordinal=1,
        target="Lnet/minecraft/client/render/TextRenderer;draw(Ljava/lang/String;III)I"))
    private int gore$boardScore(TextRenderer text,String score,int x,int y,int color){
        return Mod.BOARD.enabled&&Mod.BOARD.get(4)!=0?x:gore$boardText(text,score,x,y,color);
    }
    @Redirect(method="renderScoreboardObjective",at=@At(value="INVOKE",ordinal=2,
        target="Lnet/minecraft/client/render/TextRenderer;draw(Ljava/lang/String;III)I"))
    private int gore$boardTitle(TextRenderer text,String title,int x,int y,int color){
        return Mod.BOARD.enabled&&Mod.BOARD.get(6)==0?x:gore$boardText(text,title,x,y,color);
    }

    @Unique private int gore$boardText(TextRenderer text,String value,int x,int y,int color){
        if(Mod.BOARD.enabled)color=StudioColors.tintText(color,Mod.BOARD.get(8));
        return Mod.BOARD.enabled&&Mod.BOARD.get(7)!=0
            ?text.drawWithShadow(value,x,y,color):text.draw(value,x,y,color);
    }
    @Redirect(method="render(F)V",at=@At(value="INVOKE",
        target="Lnet/minecraft/client/gui/overlay/PlayerTabOverlay;render(ILnet/minecraft/scoreboard/Scoreboard;Lnet/minecraft/scoreboard/ScoreboardObjective;)V"))
    private void gore$tabScale(PlayerTabOverlay tab,int width,Scoreboard scores,ScoreboardObjective objective){
        if(!Mod.TAB.enabled){tab.render(width,scores,objective);return;}
        float scale=Mod.TAB.get(0)/100f;
        int layoutWidth=(int)(width/scale);
        GlStateManager.pushMatrix();
        try{GlStateManager.scalef(scale,scale,1);tab.render(layoutWidth,scores,objective);}
        finally{GlStateManager.popMatrix();}
    }
}
