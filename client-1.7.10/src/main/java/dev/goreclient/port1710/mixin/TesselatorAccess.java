package dev.goreclient.port1710.mixin;

import net.minecraft.client.render.vertex.Tesselator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/** For ParticleCrowd. */
@Mixin(Tesselator.class)
public interface TesselatorAccess {
    @Invoker("<init>") static Tesselator gore1710$create(int ints) { throw new AssertionError(); }
    @Accessor("vertexBuffer") int[] gore1710$vertices();
    @Accessor("index") int gore1710$index();
    @Accessor("tesselating") void gore1710$tesselating(boolean on);
    @Invoker("clear") void gore1710$drop();
    @Accessor("index") void gore1710$setIndex(int index);
    @Accessor("vertexCount") void gore1710$count(int count);
    @Accessor("colored") void gore1710$colored(boolean on);
    @Accessor("textured") void gore1710$textured(boolean on);
    @Accessor("hasBrightness") void gore1710$lit(boolean on);
}
