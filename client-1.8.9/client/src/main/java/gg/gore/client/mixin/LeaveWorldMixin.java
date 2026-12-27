package gg.gore.client.mixin;

import com.google.common.util.concurrent.Futures;
import gg.gore.client.boot.LastWorld;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import net.minecraft.server.integrated.IntegratedServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Leaving a world could freeze the game for good: it gives the server thread a last job and waits for it, but that
 * thread ends by itself as soon as the player has left, and then nobody does the job. Once the thread is gone there are
 * no players left to remove either, so there is nothing to wait for.
 */
@Mixin(IntegratedServer.class)
abstract class LeaveWorldMixin {
    @Redirect(method = "stop", at = @At(value = "INVOKE", remap = false,
            target = "Lcom/google/common/util/concurrent/Futures;getUnchecked(Ljava/util/concurrent/Future;)Ljava/lang/Object;"))
    private Object gore$lastJob(Future<?> job) {
        Thread server = ((ServerThreadAccessor) this).gore$thread();
        LastWorld.saving = server;
        while (true) {
            try {
                return job.get(20, TimeUnit.MILLISECONDS);
            } catch (TimeoutException waiting) {
                if (server == null || !server.isAlive()) return null;
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
                return null;
            } catch (ExecutionException failed) {
                return Futures.getUnchecked(job);
            }
        }
    }
}
