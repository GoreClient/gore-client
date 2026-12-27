package gg.gore.client.mixin;

import gg.gore.client.performance.p05.StatusIconRun;
import gg.gore.client.studio.VanillaHudLayout;
import gg.gore.client.performance.p05.P05StackGuard;
import net.minecraft.client.gui.GameGui;
import net.minecraft.client.gui.GuiElement;
import net.minecraft.client.render.Window;
import net.minecraft.client.render.vertex.BufferBuilder;
import net.minecraft.client.render.vertex.DefaultVertexFormat;
import net.minecraft.client.render.vertex.Tesselator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** The audited status-bar owner has no GL-state calls between its icon draws. */
@Mixin(GameGui.class)
abstract class StatusIconBatchMixin extends GuiElement {
    @Unique private static final boolean gore$p05StatusEnabled =
            Boolean.getBoolean("gore.performance.p05StatusIcons")
                    && !Boolean.getBoolean("gore.performance.p05StatusIcons.forceOff");
    @Shadow private void renderStatusBars(Window window) { throw new AssertionError(); }
    @Unique private StatusIconRun gore$p05StatusRun;
    @Unique private Window gore$statusWindow;
    @Unique private int gore$transformed=-1;
    @Unique private boolean gore$statusPushed;
    @Unique private boolean gore$p05StatusActive;
    @Unique private double gore$p05StatusX,gore$p05StatusY,gore$p05StatusZ;

    // Wrap the actual private owner call, so exception exit cannot leak a pending run.
    @Redirect(method="render(F)V",at=@At(value="INVOKE",
            target="Lnet/minecraft/client/gui/GameGui;renderStatusBars(Lnet/minecraft/client/render/Window;)V"))
    private void gore$p05StatusScope(GameGui gui,Window window) {
        if (!VanillaHudLayout.visible(VanillaHudLayout.STATUS)) return;
        if(gore$statusWindow!=null || !gg.gore.client.studio.StudioConfig.Mod.VANILLA_HUD.enabled){
            gg.gore.client.studio.SaturationBar.begin();
            gore$drawStatusGroup(gui,window);
            gore$saturation();
            return;
        }
        // The matrix scope must include the final buffered flush.
        boolean pushed=VanillaHudLayout.begin(VanillaHudLayout.STATUS,window);
        gore$statusWindow=window;
        gg.gore.client.studio.SaturationBar.begin();
        try {
            gore$drawStatusGroup(gui,window);
            VanillaHudLayout.end(gore$statusPushed);
            gore$statusPushed=false;
            gore$transformed=-1;
            gore$saturation();
        }
        finally {
            VanillaHudLayout.end(gore$statusPushed);
            gore$statusWindow=null;
            gore$statusPushed=false;
            gore$transformed=-1;
            VanillaHudLayout.end(pushed);
        }
    }

    /** Saturation goes on top, in the place and size the drumsticks have. */
    @Unique private void gore$saturation(){
        if(!gg.gore.client.studio.StudioConfig.Mod.HUNGER_SATURATION.enabled)return;
        boolean pushed=gore$statusWindow!=null&&VanillaHudLayout.begin(VanillaHudLayout.FOOD,gore$statusWindow);
        try{gg.gore.client.studio.SaturationBar.draw(net.minecraft.client.Minecraft.getInstance());}finally{VanillaHudLayout.end(pushed);}
    }

    @Unique private void gore$drawStatusGroup(GameGui gui,Window window) {
        if (gore$p05StatusActive) {
            gore$p05FlushStatus();
            gore$p05StatusActive=false;
            try { renderStatusBars(window); }
            finally { gore$p05StatusActive=true; }
            return;
        }
        if (!gore$p05StatusEnabled || gui.getClass()!=GameGui.class || !P05StackGuard.allowed()) {
            renderStatusBars(window);
            return;
        }
        Tesselator tess=Tesselator.getInstance();
        BufferBuilder buffer=tess.getBuffer();
        if (tess.getClass()!=Tesselator.class || buffer.getClass()!=BufferBuilder.class
                || !(buffer instanceof ParticleBufferAccess) || ((ParticleBufferAccess)buffer).gore$p05Building()) {
            renderStatusBars(window);
            return;
        }
        if (gore$p05StatusRun==null) gore$p05StatusRun=new StatusIconRun(128);
        gore$p05StatusActive=true;
        Throwable failure=null;
        try {
            renderStatusBars(window);
        } catch (RuntimeException | Error thrown) {
            failure=thrown;
            throw thrown;
        } finally {
            try { gore$p05FlushStatus(); }
            catch (RuntimeException | Error flushFailure) {
                if (failure==null) throw flushFailure;
                if (failure!=flushFailure) failure.addSuppressed(flushFailure);
            }
            finally {
                gore$p05StatusRun.clear();
                gore$p05StatusActive=false;
            }
        }
    }

    @Redirect(method="renderStatusBars",at=@At(value="INVOKE",
            target="Lnet/minecraft/client/gui/GameGui;drawTexture(IIIIII)V"))
    private void gore$p05StatusIcon(GameGui gui,int x,int y,int u,int v,int w,int h) {
        if(gore$statusWindow!=null){
            int group=VanillaHudLayout.statusKind(u,v,w,h);
            if(group>=0&&!VanillaHudLayout.visible(group))return;
            x=VanillaHudLayout.iconX(group,x,gore$statusWindow);
            int next=VanillaHudLayout.custom(group)?group:-1;
            if(next!=gore$transformed){
                if(gore$p05StatusActive)gore$p05FlushStatus();
                VanillaHudLayout.end(gore$statusPushed);
                gore$statusPushed=false;
                gore$transformed=next;
                if(next>=0)gore$statusPushed=VanillaHudLayout.begin(next,gore$statusWindow);
            }
        }
        gg.gore.client.studio.SaturationBar.icon(x,y,u,v);
        if (!gore$p05StatusActive) {gui.drawTexture(x,y,u,v,w,h);return;}
        Tesselator tess=Tesselator.getInstance();
        BufferBuilder buffer=tess.getBuffer();
        if (buffer.getClass()!=BufferBuilder.class || !(buffer instanceof ParticleBufferAccess)) {
            if (gore$p05StatusRun.size()!=0) throw new IllegalStateException("Status icon builder changed during owned scope");
            gui.drawTexture(x,y,u,v,w,h);
            return;
        }
        ParticleBufferAccess access=(ParticleBufferAccess)buffer;
        double ox=access.gore$p05OffsetX(),oy=access.gore$p05OffsetY(),oz=access.gore$p05OffsetZ();
        if (access.gore$p05Building()) {
            // Vanilla's next draw would reject the occupied builder. Never touch it.
            gore$p05StatusRun.clear();
            gui.drawTexture(x,y,u,v,w,h);
            return;
        }
        if (gore$p05StatusRun.size()!=0 && (Double.doubleToRawLongBits(ox)!=Double.doubleToRawLongBits(gore$p05StatusX)
                || Double.doubleToRawLongBits(oy)!=Double.doubleToRawLongBits(gore$p05StatusY)
                || Double.doubleToRawLongBits(oz)!=Double.doubleToRawLongBits(gore$p05StatusZ))) gore$p05FlushStatus();
        gore$p05StatusX=ox;gore$p05StatusY=oy;gore$p05StatusZ=oz;
        if (!gore$p05StatusRun.append(x,y,u,v,w,h,drawOffset)) {
            gore$p05FlushStatus();
            if (!gore$p05StatusRun.append(x,y,u,v,w,h,drawOffset)) throw new AssertionError("empty icon run");
        }
    }

    @Unique private void gore$p05FlushStatus() {
        if (gore$p05StatusRun==null || gore$p05StatusRun.size()==0) return;
        Tesselator tess=Tesselator.getInstance();
        BufferBuilder buffer=tess.getBuffer();
        if (buffer.getClass()!=BufferBuilder.class || !(buffer instanceof ParticleBufferAccess)) {
            gore$p05StatusRun.clear();
            throw new IllegalStateException("Status icon builder changed during owned scope");
        }
        ParticleBufferAccess access=(ParticleBufferAccess)buffer;
        if (access.gore$p05Building()) {
            gore$p05StatusRun.clear();
            throw new IllegalStateException("Already building!");
        }
        // Use the same global builder as vanilla, and restore its current offset.
        double x=access.gore$p05OffsetX(),y=access.gore$p05OffsetY(),z=access.gore$p05OffsetZ();
        try {
            buffer.offset(gore$p05StatusX,gore$p05StatusY,gore$p05StatusZ);
            buffer.begin(7,DefaultVertexFormat.POSITION_TEX);
            gore$p05StatusRun.emit(buffer);
            tess.end();
        } finally {
            buffer.offset(x,y,z);
            gore$p05StatusRun.clear();
        }
    }
}
