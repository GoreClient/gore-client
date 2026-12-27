package dev.goreclient.port1710.mixin;

import dev.goreclient.port1710.performance.ParticleCrowd;
import net.minecraft.client.render.vertex.Tesselator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(Tesselator.class)
abstract class TesselatorPieceMixin implements ParticleCrowd.ParticleCrowdMark {
    @Unique private ParticleCrowd.Piece gore1710$piece;

    @Override public void gore1710$piece(Object piece) { gore1710$piece = (ParticleCrowd.Piece) piece; }
    @Override public ParticleCrowd.Piece gore1710$piece() { return gore1710$piece; }
}
