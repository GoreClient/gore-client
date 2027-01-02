package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.guard.PortFolders;
import dev.goreclient.port1710.hud.*;
import dev.goreclient.port1710.studio.*;
import net.minecraft.client.Minecraft;
import org.lwjgl.input.Mouse;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class ClientLifecycle {
    @org.spongepowered.asm.mixin.Mutable @org.spongepowered.asm.mixin.Final @org.spongepowered.asm.mixin.Shadow
    private net.minecraft.client.Session session;

    @Inject(method="tick()V",at=@At("HEAD"),require=1,allow=1)
    private void gore$accounts(CallbackInfo ci) {
        Minecraft game=(Minecraft)(Object)this;
        net.minecraft.client.Session next=gg.gore.menu.LiveAccounts.tick(game);
        if(next==null)return;
        net.minecraft.client.Session old=session;
        session=next;
        if(!old.getProfile().getId().equals(next.getProfile().getId())){
            game.getUserProperties().clear();
        }
        dev.goreclient.port1710.studio.GoreCloudCosmetics.sessionChanged(game,old,next);
    }
    @Shadow private static int currentFps;
    @Unique private boolean gore1710$ready;

    @Inject(method="shutdown()V",at=@At("HEAD"),require=1,allow=1)
    private void gore1710$stopPresence(CallbackInfo ci) {
        DiscordPresence.shutdown();
    }
    // TAIL excludes the inactive-window and already-focused early returns.
    @Inject(method="lockMouse()V",at=@At("TAIL"),require=1,allow=1)
    private void gore1710$resumeKeys(CallbackInfo ci){
        if(gore1710$ready)StudioInput.resumeHeldKeys((Minecraft)(Object)this);
    }
    @Inject(method="unlockMouse()V",at=@At("HEAD"),require=1,allow=1)
    private void gore1710$releaseMouse(CallbackInfo ci) {
        StudioInput.suspendHudVisibility();
    }

    @Inject(method="init()V",at=@At("HEAD"))
    private void gore1710$validate(CallbackInfo ci) {
        PortFolders.requireGame(((Minecraft)(Object)this).gameDir.toPath());
    }
    @Inject(method="init()V",at=@At("RETURN"))
    private void gore1710$init(CallbackInfo ci){
        GoreCloudCosmetics.startup((Minecraft)(Object)this);
        HudProfiles.load();
        StudioConfig.load();
        dev.goreclient.port1710.performance.RenderOptions.load();
        dev.goreclient.port1710.performance.PresentTuning.apply(((Minecraft)(Object)this).options.fullscreen);
        Waypoints.load();
        gore1710$ready = true;
    }
    /** Every frame, as on 1.8.9: 20 checks a second miss a quick tap. */
    @Inject(method="runGame()V",at=@At("HEAD"))
    private void gore1710$keys(CallbackInfo ci) {
        if (gore1710$ready) { StudioInput.tick((Minecraft)(Object)this); dev.goreclient.port1710.clips.Replay.input(); }
    }
    @Inject(method="tick()V",at=@At("RETURN"))
    private void gore1710$tick(CallbackInfo ci) {
        if (!gore1710$ready) return;
        Minecraft game=(Minecraft)(Object)this;
        DiscordPresence.playing(game.world!=null && game.player!=null);
        HudOverlay.fps=currentFps;
        dev.goreclient.port1710.hud.HudOverlay.trackSession((Minecraft)(Object)this);
        StudioInput.tickHudVisibility(game);
        dev.goreclient.port1710.studio.SneakEase.tick(game.camera);
        GoreCloudCosmetics.tick((Minecraft)(Object)this);
        dev.goreclient.port1710.party.Party.tick(game);
        dev.goreclient.port1710.party.SupportInfo.tick(game);
        if (game.screen instanceof net.minecraft.client.gui.screen.menu.TitleScreen && dev.goreclient.port1710.studio.GoreCloudCosmetics.online()) {
            net.minecraft.client.gui.screen.Screen notice = dev.goreclient.port1710.gui.SupportNotice.due(game.screen);
            if (notice != null) game.openScreen(notice);
        }
        dev.goreclient.port1710.studio.Saturation.tick(game);
        dev.goreclient.port1710.studio.BlockhitSound.tick(game);
        dev.goreclient.port1710.party.NickCheck.tick(game);
        dev.goreclient.port1710.studio.OptifineCapes.tick(game);
        dev.goreclient.port1710.performance.ClearGlass.tick(game);
        dev.goreclient.port1710.clips.Moment.tick(game);
    }
    @Inject(method="doPick()V",at=@At("HEAD"),cancellable=true,require=1,allow=1)
    private void gore1710$pingNotPick(CallbackInfo ci) {
        if (gore1710$ready && dev.goreclient.port1710.party.Pings.takesPick((Minecraft)(Object)this)) ci.cancel();
    }
    @Redirect(method="tick()V",at=@At(value="INVOKE",
        target="Lorg/lwjgl/input/Mouse;getEventDWheel()I",remap=false),require=1,allow=1)
    private int gore1710$zoomWheel(){
        int delta=Mouse.getEventDWheel();
        return gore1710$ready?StudioInput.wheel((Minecraft)(Object)this,delta):delta;
    }
    @Inject(method="tick()V",at=@At(value="INVOKE",
        target="Lorg/lwjgl/input/Mouse;getEventButton()I",remap=false),require=1,allow=1)
    private void gore1710$countOriginalEvent(CallbackInfo ci) {
        Minecraft game=(Minecraft)(Object)this;
        if(gore1710$ready && game.world!=null && game.screen==null && game.focused && Mouse.getEventButtonState()
                && HudProfiles.get().countsClicks())
            ClickRate.GAME.press(game.world,Mouse.getEventButton(),System.nanoTime());
    }
}
