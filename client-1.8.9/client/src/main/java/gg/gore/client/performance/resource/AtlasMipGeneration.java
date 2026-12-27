package gg.gore.client.performance.resource;

/** Only the synchronous atlas owner may memoize, and only during its own generation. */
public final class AtlasMipGeneration {
    private static final ThreadLocal<Scope> ACTIVE = new ThreadLocal<>();
    private static final long CAP = 8L * 1024 * 1024;
    private static final int ENTRIES = 32;
    private AtlasMipGeneration() {}

    private static final class Scope {
        final Object atlas;
        final FrameMipMemo memo;
        Object sprite;
        boolean valid = true;
        Scope(Object atlas, FrameMipMemo.Kernel kernel) { this.atlas = atlas; memo = new FrameMipMemo(kernel, CAP, ENTRIES); }
        void invalidate() { valid = false; memo.clear(); }
    }

    /** The original load is invoked exactly once; nothing is published or retained by this scope. */
    public static void load(Object atlas, boolean eligible, FrameMipMemo.Kernel kernel, Runnable original) {
        Scope outer = ACTIVE.get();
        if (outer != null) {
            // Unknown/reentrant atlas ownership: suspend and invalidate the outer generation.
            outer.invalidate(); ACTIVE.remove();
            try { original.run(); } finally { ACTIVE.set(outer); }
            return;
        }
        if (!eligible) { original.run(); return; }
        Scope scope = new Scope(atlas, kernel);
        ACTIVE.set(scope);
        try { original.run(); }
        finally { scope.invalidate(); ACTIVE.remove(); }
    }

    /** Scope only the actual atlas invocation of an ordinary sprite's applyMipmaps. */
    public static void sprite(Object atlas, Object sprite, boolean eligible, Runnable original) {
        Scope scope = ACTIVE.get();
        if (scope == null || !scope.valid || scope.atlas != atlas || !eligible || scope.sprite != null) {
            if (scope != null) {
                if (scope.atlas != atlas || scope.sprite != null) scope.invalidate();
                Object previous = scope.sprite; scope.sprite = null;
                try { original.run(); }
                catch (RuntimeException | Error failure) { scope.invalidate(); throw failure; }
                finally { scope.sprite = previous; }
            } else original.run();
            return;
        }
        scope.sprite = sprite;
        try { original.run(); }
        catch (RuntimeException | Error failure) { scope.invalidate(); throw failure; }
        finally { scope.sprite = null; }
    }

    public static int[][] generate(Object sprite, boolean eligible, int level, int width, int[][] input, FrameMipMemo.Kernel original) {
        Scope scope = ACTIVE.get();
        if (scope == null || !scope.valid || !eligible || scope.sprite != sprite) return original.generate(level, width, input);
        try { return scope.memo.generate(level, width, input); }
        catch (RuntimeException | Error failure) { scope.invalidate(); throw failure; }
    }
}
