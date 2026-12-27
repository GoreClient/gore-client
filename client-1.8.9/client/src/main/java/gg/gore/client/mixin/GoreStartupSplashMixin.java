package gg.gore.client.mixin;

import gg.gore.client.boot.BootSplash;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class GoreStartupSplashMixin {
    @Unique private BootSplash goreBoot$splash;

    @Inject(method="init()V",at=@At(value="INVOKE",
        target="Lnet/minecraft/client/render/pipeline/RenderTarget;setClearColor(FFFF)V",
        shift=At.Shift.AFTER),require=1,allow=1)
    private void goreBoot$first(CallbackInfo ci) {
        if (Boolean.getBoolean("gore.startupSplash.vanilla")) return;
        java.nio.file.Path settings;
        try { settings = ((Minecraft)(Object)this).gameDir.toPath().resolve("config/gore-studio.properties"); }
        catch (RuntimeException unsafeSettings) { settings = null; }
        goreBoot$splash = new BootSplash(settings);
        goreBoot$splash.checkpoint();
    }

    @Inject(method="init()V",at={
        @At(value="INVOKE", target="Lnet/minecraft/client/Minecraft;reloadResources()V",shift=At.Shift.AFTER),
        @At(value="INVOKE", target="Lnet/minecraft/client/render/GameRenderer;<init>(Lnet/minecraft/client/Minecraft;Lnet/minecraft/client/resource/manager/ResourceManager;)V",shift=At.Shift.AFTER)
    },require=2,allow=2)
    private void goreBoot$working(CallbackInfo ci) {
        if(goreBoot$splash!=null) goreBoot$splash.checkpoint();
    }

    @Inject(method="renderLoadingScreen(Lnet/minecraft/client/render/texture/TextureManager;)V",at=@At(value="INVOKE",target="Lnet/minecraft/client/Minecraft;updateDisplay()V",shift=At.Shift.BEFORE),require=1,allow=1)
    private void goreBoot$replaceVanillaPaint(CallbackInfo ci) {
        if(goreBoot$splash!=null) goreBoot$splash.render(true);
    }

    @Inject(method="init()V",at=@At(value="INVOKE",target="Lnet/minecraft/client/Minecraft;openScreen(Lnet/minecraft/client/gui/screen/Screen;)V",
        shift=At.Shift.BEFORE),require=2,allow=2)
    private void goreBoot$handoff(CallbackInfo ci) {
        BootSplash splash=goreBoot$splash;
        goreBoot$splash=null;
        if (splash!=null) splash.checkpoint();
    }

    @Inject(method="init()V",at=@At("RETURN"),require=1,allow=1)
    private void goreBoot$end(CallbackInfo ci) { goreBoot$splash=null; }
}

