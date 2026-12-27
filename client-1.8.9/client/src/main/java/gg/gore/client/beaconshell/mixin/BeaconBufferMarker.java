package gg.gore.client.beaconshell.mixin;

import net.minecraft.client.render.vertex.BufferBuilder;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value=BufferBuilder.class,priority=100)
abstract class BeaconBufferMarker {}
