package gg.gore.client.mixin;

import gg.gore.client.studio.StudioConfig;
import gg.gore.client.studio.GoreCloudCosmetics;
import gg.gore.client.studio.GorePeerAppearance;
import gg.gore.client.studio.StudioColors;
import gg.gore.client.studio.StudioConfig.Mod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.overlay.PlayerTabOverlay;
import net.minecraft.client.network.PlayerInfo;
import net.minecraft.client.render.TextRenderer;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerTabOverlay.class)
abstract class StudioTabMixin {
    @Shadow private Text header;
    @Shadow private Text footer;

    @Unique private int gore$badgeMargin;
    @Unique private PlayerInfo gore$badgeRow;

    @Inject(method="render",at=@At("HEAD"))
    private void gore$tabStart(int width,net.minecraft.scoreboard.Scoreboard scores,
            net.minecraft.scoreboard.ScoreboardObjective objective,CallbackInfo ci){
        gore$badgeRow=null;
        gore$badgeMargin=width>=260&&GoreCloudCosmetics.anyBadges(Minecraft.getInstance())?9:0;
    }

    @Inject(method="render",at=@At("RETURN"))
    private void gore$tabFinish(int width,net.minecraft.scoreboard.Scoreboard scores,
            net.minecraft.scoreboard.ScoreboardObjective objective,CallbackInfo ci){
        gore$badgeRow=null;gore$badgeMargin=0;
    }

    // Only the first max call (named layout local 6) combines display name widths.
    @Redirect(method="render",at=@At(value="INVOKE",ordinal=0,target="Ljava/lang/Math;max(II)I",remap=false),require=1,allow=1)
    private int gore$tabBadgeWidth(int previous,int nameWidth){
        return Math.max(previous,nameWidth+gore$badgeMargin);
    }

    // The first getDisplayName sizes columns; the second is the actual drawn row.
    @Redirect(method="render",at=@At(value="INVOKE",ordinal=1,
        target="Lnet/minecraft/client/gui/overlay/PlayerTabOverlay;getDisplayName(Lnet/minecraft/client/network/PlayerInfo;)Ljava/lang/String;"),
        require=1,allow=1)
    private String gore$tabRow(PlayerTabOverlay overlay,PlayerInfo row){
        gore$badgeRow=gore$badgeMargin!=0?row:null;
        return overlay.getDisplayName(row);
    }



    @Inject(method="renderPing",at=@At("HEAD"),cancellable=true)
    private void gore$pingNumber(int columnWidth,int x,int y,PlayerInfo info,CallbackInfo callback){
        if(!Mod.TAB.enabled)return;
        if(Mod.TAB.get(4)==0){
            callback.cancel();
            return;
        }
        if(Mod.TAB.get(3)==0)return;
        TextRenderer text=Minecraft.getInstance().gui.getTextRenderer();
        int latency=info.getPing();
        String ping=gg.gore.client.hud.TabPingLabels.get(latency);
        int color=latency<0?StudioConfig.WHITE:latency>150?StudioConfig.GOLD:StudioConfig.MINT;
        // Vanilla reserves 13 pixels for ping; never paint digits over the name or score.
        int width=text.getWidth(ping), right=x+columnWidth-2;
        boolean shadow=Mod.TAB.get(8)!=0;
        if(width<=11){
            text.draw(ping,right-width,y,color,shadow);
        }else{
            GlStateManager.pushMatrix();
            try{
                GlStateManager.translatef(right,y,0);
                GlStateManager.scalef(11f/width,1,1);
                text.draw(ping,-width,0,color,shadow);
            }finally{GlStateManager.popMatrix();}
        }
        callback.cancel();
    }

    @ModifyArg(method="render",at=@At(value="INVOKE",
        target="Lnet/minecraft/client/gui/overlay/PlayerTabOverlay;fill(IIIII)V"),index=4)
    private int gore$tabTint(int color){
        if(!Mod.TAB.enabled)return color;
        int a=Math.min(255,(color>>>24)*Mod.TAB.get(1)/45);
        return a<<24|(StudioColors.argb(Mod.TAB.get(2))&0xffffff);
    }

    // Slot 11 in the pinned 1.8.9 renderer holds the vanilla show-heads decision.
    // Filter only while the debug frame declares this slot as a live boolean.
    // These three reads govern column width, head drawing, and ping placement.
    @ModifyVariable(method="render",at=@At("LOAD"),index=11,require=3,allow=3)
    private boolean gore$tabHeads(boolean vanilla){
        return vanilla&&(!Mod.TAB.enabled||Mod.TAB.get(5)!=0);
    }

    @Redirect(method="render",at=@At(value="FIELD",
        target="Lnet/minecraft/client/gui/overlay/PlayerTabOverlay;header:Lnet/minecraft/text/Text;"),require=2,allow=2)
    private Text gore$tabHeader(PlayerTabOverlay self){
        return Mod.TAB.enabled&&Mod.TAB.get(6)==0?null:header;
    }

    @Redirect(method="render",at=@At(value="FIELD",
        target="Lnet/minecraft/client/gui/overlay/PlayerTabOverlay;footer:Lnet/minecraft/text/Text;"),require=2,allow=2)
    private Text gore$tabFooter(PlayerTabOverlay self){
        return Mod.TAB.enabled&&Mod.TAB.get(7)==0?null:footer;
    }

    @Redirect(method="render",at=@At(value="INVOKE",
        target="Lnet/minecraft/client/render/TextRenderer;drawWithShadow(Ljava/lang/String;FFI)I"),require=4,allow=4)
    private int gore$tabText(TextRenderer text,String value,float x,float y,int color){
        PlayerInfo row=gore$badgeRow;
        gore$badgeRow=null;
        if(row!=null){
            GorePeerAppearance.drawTabBadge(Minecraft.getInstance(),row,(int)x,(int)y);
            x+=gore$badgeMargin;
        }
        if(Mod.TAB.enabled)color=StudioColors.tintText(color,Mod.TAB.get(9));
        return Mod.TAB.enabled&&Mod.TAB.get(8)==0
            ?text.draw(value,x,y,color,false):text.drawWithShadow(value,x,y,color);
    }
}
