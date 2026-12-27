package gg.gore.client.performance.p05;

import net.minecraft.util.math.BlockPos;
import net.minecraft.world.biome.Biome;

/** Retains only the deterministic temperature sample, never a mutable world query. */
public final class WeatherColumnTemperatures {
    // The widest vanilla weather square is 21x21. Modulo 32 gives every column
    // in that square a distinct slot, including negative coordinates and moves.
    private static final int SLOTS = 32 * 32;
    private final int[] xs = new int[SLOTS], ys = new int[SLOTS], zs = new int[SLOTS];
    private final int[] baseBits = new int[SLOTS];
    private final float[] values = new float[SLOTS];
    private final Thread owner = Thread.currentThread();
    private boolean previousPass;
    private int previousX, previousY, previousZ;

    /**
     * Admit only temporally coherent weather passes. A Manhattan displacement
     * of at most five leaves substantial overlap even in the 11x11 square.
     * Vertical movement can invalidate the lower height of every column.
     * Use long differences to avoid overflow across extreme coordinates.
     */
    public boolean beginPass(int x, int y, int z) {
        if (Thread.currentThread() != owner) return false;
        boolean reuse = previousPass && y == previousY
                && Math.abs((long)x - previousX) + Math.abs((long)z - previousZ) <= 5L;
        previousPass = true;
        previousX = x;
        previousY = y;
        previousZ = z;
        return reuse;
    }

    public float get(Biome biome, BlockPos position) {
        // Mutable is final and is the actual type allocated in renderSnowAndRain.
        // Other BlockPos subclasses may expose custom coordinate behavior.
        if (Thread.currentThread() != owner || position.getClass() != BlockPos.Mutable.class)
            return biome.getTemperature(position);
        int y = position.getY();
        float base = biome.temperature;
        // Vanilla's low-altitude path is already a field read. Never retain NaNs.
        if (y <= 64 || !Float.isFinite(base)) return biome.getTemperature(position);
        int x = position.getX(), z = position.getZ();
        int slot = (x & 31) | ((z & 31) << 5);
        int bits = Float.floatToRawIntBits(base);
        if (xs[slot] == x && ys[slot] == y && zs[slot] == z && baseBits[slot] == bits)
            return values[slot];

        // Use the real final vanilla method on misses. Publish only a completed
        // finite result; ys starts at zero, which is never a retained altitude.
        float result = biome.getTemperature(position);
        if (Float.isFinite(result)) {
            xs[slot] = x;
            zs[slot] = z;
            baseBits[slot] = bits;
            values[slot] = result;
            ys[slot] = y;
        }
        return result;
    }
}
