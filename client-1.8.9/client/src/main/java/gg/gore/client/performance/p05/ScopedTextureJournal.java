package gg.gore.client.performance.p05;

/** Tracks only successful texture bindings within a renderer-owned scope.
 * An external call, resource reload or scope end is an explicit barrier.
 */
public final class ScopedTextureJournal {
    private Object manager, texture;
    private boolean known;

    public boolean requiresBind(Object manager, Object texture) {
        return !known || this.manager != manager || this.texture != texture;
    }

    public void bound(Object manager, Object texture) {
        this.manager = manager;
        this.texture = texture;
        known = true;
    }

    public void barrier() {
        known = false;
        manager = null;
        texture = null;
    }
}
