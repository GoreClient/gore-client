package gg.gore.client.mixin;

import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** {@code getThread()} is only there on a dedicated server: the loader strips it from the client. */
@Mixin(MinecraftServer.class)
public interface ServerThreadAccessor {
    @Accessor("thread")
    Thread gore$thread();
}
