package gg.gore.client.weathergeometry.mixin;
import net.minecraft.client.render.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
@Mixin(value=GameRenderer.class,priority=500)
abstract class WeatherGeometryMarker {}
