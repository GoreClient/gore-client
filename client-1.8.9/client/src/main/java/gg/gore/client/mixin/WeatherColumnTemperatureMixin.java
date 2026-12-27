package gg.gore.client.mixin;

import gg.gore.client.performance.p05.WeatherColumnTemperatures;
import gg.gore.client.performance.p05.WeatherColumnStackGuard;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.LocalCapture;

@Mixin(value = GameRenderer.class, priority = 900)
abstract class WeatherColumnTemperatureMixin {
    @Unique private static final boolean gore$p05WeatherColumnsRequested =
            Boolean.getBoolean("gore.performance.p05WeatherColumns")
            && !Boolean.getBoolean("gore.performance.p05WeatherColumns.forceOff");
    @Unique private WeatherColumnTemperatures gore$p05WeatherColumnTemperatures;
    @Unique private WeatherColumnTemperatures gore$p05WeatherActive;

    // Use the original floor coordinates already computed by the wet pass.
    // No additional camera/world queries, no cancellation, and no GL changes.
    @Inject(method = "renderSnowAndRain(F)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/render/vertex/Tesselator;getInstance()Lnet/minecraft/client/render/vertex/Tesselator;"),
            locals = LocalCapture.CAPTURE_FAILSOFT, require = 0)
    private void gore$p05WeatherBegin(float delta, CallbackInfo ci, float rain,
            Entity camera, World world, int x, int y, int z) {
        gore$p05WeatherActive = null;
        if (!gore$p05WeatherColumnsRequested || ((Object)this).getClass() != GameRenderer.class
                || !WeatherColumnStackGuard.allowed()) return;
        if (gore$p05WeatherColumnTemperatures == null)
            gore$p05WeatherColumnTemperatures = new WeatherColumnTemperatures();
        if (gore$p05WeatherColumnTemperatures.beginPass(x, y, z))
            gore$p05WeatherActive = gore$p05WeatherColumnTemperatures;
    }

    @Redirect(method = "renderSnowAndRain(F)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/biome/Biome;getTemperature(Lnet/minecraft/util/math/BlockPos;)F"),
            require = 0)
    private float gore$p05WeatherColumnTemperature(Biome biome, BlockPos position) {
        WeatherColumnTemperatures active = gore$p05WeatherActive;
        return active == null ? biome.getTemperature(position) : active.get(biome, position);
    }
}
