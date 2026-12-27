package gg.gore.client.cloudreplay.mixin;

import net.minecraft.client.render.vertex.BufferBuilder;
import net.minecraft.client.render.vertex.BufferUploader;
import net.minecraft.client.render.vertex.Tesselator;
import net.minecraft.client.render.world.WorldRenderer;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value={WorldRenderer.class,BufferBuilder.class,Tesselator.class,BufferUploader.class}, priority=50)
abstract class FancyCloudMarker {}
