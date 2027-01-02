package gg.gore.client.mixin;

import gg.gore.client.hud.ClickRate;
import gg.gore.client.hud.HudProfiles;
import gg.gore.client.performance.FrameCapture;
import gg.gore.client.performance.FrameDiagnostics;
import gg.gore.client.performance.FramePhaseDiagnostics;
import gg.gore.client.performance.FramePhaseDiagnostics.Phase;
import gg.gore.client.performance.RenderOptions;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.DemoScreen;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.server.world.DemoServerWorld;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class MinecraftMixin implements gg.gore.client.clips.Export.Target {
    @org.spongepowered.asm.mixin.Shadow private net.minecraft.client.render.pipeline.RenderTarget renderTarget;
    @Override public void gore$target(net.minecraft.client.render.pipeline.RenderTarget target) { renderTarget = target; }

    @Inject(method = "openScreen", at = @At("HEAD"), cancellable = true, require = 1)
    private void gore$clipKeepsScreen(net.minecraft.client.gui.screen.Screen next, CallbackInfo ci) {
        if (gg.gore.client.clips.Replay.keepsScreen(next)) ci.cancel();
    }
    @Inject(method = "getTime", at = @At("HEAD"), cancellable = true, require = 1)
    private static void gore$clipTime(org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Long> ci) {
        long then = gg.gore.client.clips.Replay.millis();
        if (then >= 0) ci.setReturnValue(then);
    }

    @org.spongepowered.asm.mixin.Mutable @org.spongepowered.asm.mixin.Final @org.spongepowered.asm.mixin.Shadow
    private net.minecraft.client.Session session;
    @org.spongepowered.asm.mixin.Final @org.spongepowered.asm.mixin.Shadow
    private com.mojang.authlib.properties.PropertyMap profileProperties;

    @Inject(method="tick()V",at=@At("HEAD"),require=1,allow=1)
    private void gore$accounts(CallbackInfo ci) {
        Minecraft game=(Minecraft)(Object)this;
        net.minecraft.client.Session next=gg.gore.menu.LiveAccounts.tick(game);
        if(next==null)return;
        net.minecraft.client.Session old=session;
        session=next;
        if(!old.getProfile().getId().equals(next.getProfile().getId())){
            game.getUserProperties().clear();
            profileProperties.clear();
        }
        gg.gore.client.studio.GoreCloudCosmetics.sessionChanged(game,old,next);
    }
    @org.spongepowered.asm.mixin.Shadow private int attackCooldown;

    @Inject(method = "doAttack()V", at = @At("HEAD"), require = 1, allow = 1)
    private void gore$hitDelayFix(CallbackInfo ci) {
        // Every click counts, whatever set the counter: a miss, a closed menu or the window getting focus.
        // From https://github.com/ghast/HitDelayFixMod (MIT License, Copyright (c) 2020-2024 AuraSide, Inc.).
        if (gg.gore.client.studio.StudioConfig.Mod.HIT_DELAY_FIX.enabled) {
            attackCooldown = 0;
        }
    }

    @org.spongepowered.asm.mixin.injection.Redirect(method = "runGame", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/render/GameRenderer;render(FJ)V"))
    private void gore$timedView(net.minecraft.client.render.GameRenderer renderer, float delta, long time) {
        if (gg.gore.client.clips.Replay.active()) { gg.gore.client.clips.Replay.frame(renderer); return; }
        gg.gore.client.performance.TrialFrames.render((Minecraft) (Object) this, renderer, delta, time);
        gg.gore.client.clips.Moment.drawn((Minecraft) (Object) this, delta);
    }
    @org.spongepowered.asm.mixin.injection.Redirect(method = "updateDisplay()V", at = @At(value="INVOKE", target="Lorg/lwjgl/opengl/Display;update()V", remap=false))
    private void gore$trialUpdate() {
        if (gg.gore.client.performance.PipelineTrial.PROFILE) gg.gore.client.performance.PipelineTrial.update((Minecraft) (Object) this);
        else gg.gore.client.performance.PresentLimit.update((Minecraft) (Object) this);
    }

    @Inject(method = {"toggleFullscreen()V", "shutdown()V"}, at = @At("HEAD"))
    private void gore$stopPresentLimit(CallbackInfo callback) {
        gg.gore.client.performance.PresentLimit.stop();
    }
    @Unique private FrameCapture gore$capture;
    @Unique private FrameDiagnostics gore$diagnostics;
    @Unique private boolean gore$benchmark;
    @Unique private boolean gore$demoStarted;
    @Unique private String gore$benchWorld;
    @Unique private boolean gore$signPlaced;

    @Inject(method = "init", at = @At("RETURN"))
    private void gore$initialize(CallbackInfo callback) {
        gg.gore.client.studio.GoreCloudCosmetics.startup((Minecraft)(Object)this);
        HudProfiles.load();
        gg.gore.client.studio.StudioConfig.load();
        gg.gore.client.studio.Waypoints.load();
        RenderOptions.load();
        gore$diagnostics = FrameDiagnostics.open();
        Minecraft minecraft = (Minecraft) (Object) this;
        gg.gore.client.performance.PresentTuning.apply(minecraft.options.fullscreen);
        gore$benchmark = minecraft.isDemo() && Boolean.getBoolean("gore.benchmark.demo");
        gore$benchWorld = System.getProperty("gore.benchmark.world");
        gore$capture = FrameCapture.configure(gore$benchmark || gore$benchWorld != null);
        if (gore$benchWorld != null) minecraft.options.pauseOnUnfocus = false;
        if (gore$benchmark && gore$capture != null) {
            minecraft.options.pauseOnUnfocus = false;
            System.out.println("event=gore_benchmark_settings width=" + minecraft.width
                + " height=" + minecraft.height + " distance=" + minecraft.options.viewDistance
                + " fps_limit=" + minecraft.options.fpsLimit + " vsync=" + minecraft.options.vsync
                + " fancy_graphics=" + minecraft.options.fancyGraphics
                + " renderer=" + GL11.glGetString(GL11.GL_RENDERER));
        }
        System.out.println("event=gore_client_ready minecraft=1.8.9");
    }

    @Inject(method = "runGame", at = @At("HEAD"))
    private void gore$beginFrame(CallbackInfo callback) {
        gg.gore.client.studio.StudioInput.tick((Minecraft) (Object) this);
        gg.gore.client.clips.Replay.input();
        FramePhaseDiagnostics.beginFrame();
    }

    @Inject(method = "runGame", at = @At("RETURN"))
    private void gore$recordFrame(CallbackInfo callback) {
        FramePhaseDiagnostics.endFrame();
        if (gore$diagnostics != null && !gore$diagnostics.sample()) gore$diagnostics = null;
        if (gore$capture == null) {
            return;
        }
        Minecraft minecraft = (Minecraft) (Object) this;
        if (gore$benchWorld != null && !gore$demoStarted && minecraft.screen instanceof TitleScreen) {
            gore$demoStarted = true;
            minecraft.startGame(gore$benchWorld, gore$benchWorld, null);
            return;
        }
        if (gore$benchmark && !gore$demoStarted && minecraft.screen instanceof TitleScreen) {
            gore$demoStarted = true;
            minecraft.startGame("Demo_World", "Demo_World", DemoServerWorld.SETTINGS);
            return;
        }
        if (gore$benchmark && minecraft.screen instanceof DemoScreen) {
            minecraft.openScreen(null);
            return;
        }
        if (gore$benchWorld != null && !gore$signPlaced && minecraft.player != null && Boolean.getBoolean("gore.debug.testSign")) {
            gore$signPlaced = true;
            minecraft.player.sendChat("/setblock ~-1 ~-2 ~4 standing_sign 8 replace {Text1:GORE,Text2:SIGNTEST,Text3:12345}");
            minecraft.player.sendChat("/setblock ~1 ~-1 ~5 standing_sign 8 replace {Text1:LEFT,Text2:two,Text4:four}");
            minecraft.player.sendChat("/setblock ~ ~-4 ~6 standing_sign 8 replace {Text1:HIGH,Text3:three}");
        }
        if (gore$capture.frame(minecraft.world, minecraft.world != null && minecraft.screen == null)) {
            gore$capture = null;
            if (gore$benchmark || gore$benchWorld != null) {
                minecraft.stop();
            }
        }
    }

    // TAIL excludes lockMouse's early returns for an inactive window or already-held focus.
    @Inject(method="lockMouse()V", at=@At("TAIL"), require=1, allow=1)
    private void gore$resumeHeldKeys(CallbackInfo ci) {
        gg.gore.client.studio.StudioInput.resumeHeldKeys((Minecraft)(Object)this);
    }

    @Inject(method="unlockMouse()V",at=@At("HEAD"),require=1,allow=1)
    private void gore$releaseHudHotkeys(CallbackInfo ci){
        gg.gore.client.studio.StudioInput.suspendHudVisibility();
    }

    @Inject(method = "shutdown()V", at = @At("HEAD"))
    private void gore$closeDiagnostics(CallbackInfo callback) {
        gg.gore.client.studio.DiscordPresence.shutdown();
        if (gore$diagnostics != null) {
            gore$diagnostics.close();
            gore$diagnostics = null;
        }
    }

    @Inject(method = "tick()V", at = @At(value = "INVOKE",
        target = "Lorg/lwjgl/input/Mouse;getEventButtonState()Z", ordinal = 0, remap = false))
    private void gore$countMousePress(CallbackInfo callback) {
        boolean countClicks = HudProfiles.get().countsClicks();
        if (!countClicks && gore$diagnostics == null) return;
        Minecraft minecraft = (Minecraft) (Object) this;
        int button = Mouse.getEventButton();
        if ((button == 0 || button == 1) && minecraft.world != null && minecraft.screen == null
            && minecraft.focused && Mouse.getEventButtonState()) {
            if (countClicks) ClickRate.GAME.press(minecraft.world, button, System.nanoTime());
            if (gore$diagnostics != null) gore$diagnostics.clickRead();
        }
    }

    @Inject(method = "updateDisplay()V", at = @At(value = "INVOKE",
        target = "Lorg/lwjgl/opengl/Display;update()V", remap = false))
    private void gore$sampleClickToSwap(CallbackInfo callback) {
        if (gore$diagnostics != null) gore$diagnostics.beforeSwap();
        FramePhaseDiagnostics.begin(Phase.DISPLAY_UPDATE);
    }

    @Inject(method = "updateDisplay()V", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
        target = "Lorg/lwjgl/opengl/Display;update()V", remap = false))
    private void gore$endDisplayUpdate(CallbackInfo callback) {
        FramePhaseDiagnostics.end(Phase.DISPLAY_UPDATE);
    }

    @Inject(method = "runGame", at = @At(value = "INVOKE",
        target = "Lorg/lwjgl/opengl/Display;sync(I)V", remap = false))
    private void gore$beginDisplayLimiter(CallbackInfo callback) {
        FramePhaseDiagnostics.begin(Phase.DISPLAY_LIMITER);
    }

    @Inject(method = "runGame", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
        target = "Lorg/lwjgl/opengl/Display;sync(I)V", remap = false))
    private void gore$endDisplayLimiter(CallbackInfo callback) {
        FramePhaseDiagnostics.end(Phase.DISPLAY_LIMITER);
    }

    @org.spongepowered.asm.mixin.injection.Redirect(method="tick()V",at=@At(value="INVOKE",
        target="Lorg/lwjgl/input/Mouse;getEventDWheel()I",remap=false),require=1,allow=1)
    private int gore$zoomWheel(){
        return gg.gore.client.studio.StudioInput.wheel((Minecraft)(Object)this,Mouse.getEventDWheel());
    }

    @Inject(method = "doPick()V", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void gore$pingNotPick(CallbackInfo callback) {
        if (gg.gore.client.party.Pings.takesPick((Minecraft)(Object)this)) callback.cancel();
    }

    @Inject(method = "tick()V", at = @At("HEAD"))
    private void gore$beginClientTick(CallbackInfo callback) {
        FramePhaseDiagnostics.begin(Phase.TICK);
    }

    @Inject(method = "tick()V", at = @At("RETURN"))
    private void gore$endClientTick(CallbackInfo callback) {
        FramePhaseDiagnostics.end(Phase.TICK);
        gg.gore.client.clips.Moment.tick((Minecraft) (Object) this);
        gg.gore.client.studio.StudioInput.tickHudVisibility((Minecraft)(Object)this);
        gg.gore.client.studio.GoreCloudCosmetics.tick((Minecraft)(Object)this);
        gg.gore.client.party.Party.tick((Minecraft)(Object)this);
        gg.gore.client.party.SupportInfo.tick(((Minecraft)(Object)this));
        if (((Minecraft)(Object)this).screen instanceof net.minecraft.client.gui.screen.TitleScreen && gg.gore.client.studio.GoreCloudCosmetics.online()) {
            net.minecraft.client.gui.screen.Screen notice = gg.gore.client.gui.SupportNotice.due(((Minecraft)(Object)this).screen);
            if (notice != null) ((Minecraft)(Object)this).openScreen(notice);
        }
        gg.gore.client.studio.BarrierOutlines.tick((Minecraft)(Object)this);
        gg.gore.client.studio.Saturation.tick((Minecraft)(Object)this);
        gg.gore.client.studio.BlockhitSound.tick((Minecraft)(Object)this);
        gg.gore.client.party.NickCheck.tick((Minecraft)(Object)this);
        gg.gore.client.studio.OptifineCapes.tick((Minecraft)(Object)this);
        gg.gore.client.performance.ClearGlass.tick((Minecraft)(Object)this);
    }

    @Inject(method = "tick()V", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/render/texture/TextureManager;tick()V"))
    private void gore$beginAtlasTick(CallbackInfo callback) {
        FramePhaseDiagnostics.begin(Phase.ATLAS);
    }

    @Inject(method = "tick()V", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
        target = "Lnet/minecraft/client/render/texture/TextureManager;tick()V"))
    private void gore$endAtlasTick(CallbackInfo callback) {
        FramePhaseDiagnostics.end(Phase.ATLAS);
    }
}
