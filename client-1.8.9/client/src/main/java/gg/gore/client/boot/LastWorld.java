package gg.gore.client.boot;

/**
 * The server thread of the world that was left last. The game forgets it at once, but it may still be saving, and two
 * servers at a time share static state: the region files, and the Ornithe config manager, which kills the second one.
 */
public final class LastWorld {
    public static volatile Thread saving;

    private LastWorld() {
    }

    public static void await() {
        Thread last = saving;
        saving = null;
        if (last == null || last == Thread.currentThread()) return;
        try {
            last.join(60000);
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        }
    }
}
