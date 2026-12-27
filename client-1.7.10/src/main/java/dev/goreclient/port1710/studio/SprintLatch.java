package dev.goreclient.port1710.studio;

import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.Executor;

/**
 * Toggle sprint's choice. Only the sprint key changes it: worlds, server transfers, respawns and
 * restarts leave it alone, and switching the mod off just pauses it.
 */
final class SprintLatch {
    private final Path file;
    private final Executor disk;
    private boolean on, held;

    SprintLatch(Path file,Executor disk){
        this.file=file;this.disk=disk;
        on="on".equals(CapePreferences.read(file));
    }
    /** @param play the player can act: in a world, no screen open, window in front */
    boolean frame(boolean enabled,boolean play,boolean down){
        if(enabled&&play&&down&&!held){
            on=!on;
            String choice=on?"on":"off";
            disk.execute(()->{
                try{CapePreferences.write(file,choice);}
                catch(IOException|RuntimeException unsaved){/* Still works until the game closes. */}
            });
        }
        held=down;
        return enabled&&on;
    }
}
