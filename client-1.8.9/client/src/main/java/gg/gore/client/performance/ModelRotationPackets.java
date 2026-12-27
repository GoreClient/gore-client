package gg.gore.client.performance;

/** Bounded render-owner cache of pure rotation arithmetic used by LiveModelBatch. */
public final class ModelRotationPackets {
    private static final boolean ENABLED = Boolean.getBoolean("gore.performance.p04PosePackets")
            && !Boolean.getBoolean("gore.performance.p04PosePackets.forceOff");
    private static final int SIZE = 32;
    private static final ModelRotationPackets OWNER = ENABLED ? new ModelRotationPackets() : null;
    private final Packet[] packets = new Packet[SIZE];
    private long hits, misses;

    public static boolean enabled() { return ENABLED; }
    public static long hits() { return OWNER == null ? 0 : OWNER.hits; }
    public static long misses() { return OWNER == null ? 0 : OWNER.misses; }

    static Packet get(float x, float y, float z) {
        return OWNER == null ? null : OWNER.lookup(x, y, z);
    }

    // No model, entity, resource, geometry or transform translation is retained.
    // A zero-only or nonfinite pose stays on the existing arithmetic path.
    Packet lookup(float x, float y, float z) {
        if (!Float.isFinite(x) || !Float.isFinite(y) || !Float.isFinite(z)
                || (x == 0f && y == 0f && z == 0f)) return null;
        int a = Float.floatToRawIntBits(x), b = Float.floatToRawIntBits(y), c = Float.floatToRawIntBits(z);
        int hash = a * 31 + b * 17 + c;
        int slot = (hash ^ (hash >>> 16) ^ (hash >>> 8)) & (SIZE - 1);
        Packet p = packets[slot];
        if (p != null && p.x == a && p.y == b && p.z == c) {
            hits++;
            return p;
        }
        misses++;
        if (p == null) packets[slot] = p = new Packet();
        p.set(a, b, c, x, y, z);
        return p;
    }

    static final class Packet {
        private int x, y, z;
        double m00, m01, m02, m10, m11, m12, m20, m21, m22;

        // Exactly the operation order of the existing CPU batch. Consume immediately.
        private void set(int a, int b, int c, float x, float y, float z) {
            double sx = sine(x), cx = cosine(x), sy = sine(y), cy = cosine(y);
            double sz = sine(z), cz = cosine(z);
            m00 = cz * cy; m01 = cz * sy * sx - sz * cx; m02 = cz * sy * cx + sz * sx;
            m10 = sz * cy; m11 = sz * sy * sx + cz * cx; m12 = sz * sy * cx - cz * sx;
            m20 = -sy; m21 = cy * sx; m22 = cy * cx;
            this.x = a; this.y = b; this.z = c;
        }

        private static double sine(float angle) { return angle == 0.0f ? angle : Math.sin(angle); }
        private static double cosine(float angle) { return angle == 0.0f ? 1.0 : Math.cos(angle); }
    }
}
