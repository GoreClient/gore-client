package gg.gore.client.beaconshell.mixin;

import net.minecraft.client.render.block.entity.BeaconRenderer;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value=BeaconRenderer.class,priority=100)
abstract class BeaconShellMarker {}
