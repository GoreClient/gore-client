package gg.gore.client.performance;

import net.minecraft.client.render.Frustum;
import net.minecraft.client.render.FrustumData;
import net.minecraft.util.math.Box;

/** Exact support-point reduction of the mapped vanilla six-plane, eight-corner test. */
public final class ExactFrustumKernel {
    public static final int FALLBACK = -1, OUTSIDE = 0, INSIDE = 1;
    private static final double COORD_LIMIT = 1e100;

    private ExactFrustumKernel() {}

    public static int test(FrustumData data, double offsetX, double offsetY, double offsetZ, Box box) {
        if (data == null || (data.getClass() != FrustumData.class && data.getClass() != Frustum.class)
                || box == null || box.getClass() != Box.class) return FALLBACK;
        return testRelative(data.frustum,
                box.minX - offsetX, box.minY - offsetY, box.minZ - offsetZ,
                box.maxX - offsetX, box.maxY - offsetY, box.maxZ - offsetZ);
    }

    public static int testRelative(float[][] planes, double x0, double y0, double z0, double x1, double y1, double z1) {
        if (planes == null || planes.length < 6
                || !(bounded(x0) && bounded(y0) && bounded(z0) && bounded(x1) && bounded(y1) && bounded(z1)
                && x0 <= x1 && y0 <= y1 && z0 <= z1)) return FALLBACK;
        for (int i = 0; i < 6; i++) {
            float[] p = planes[i];
            if (p == null || p.length < 4) return FALLBACK;
            float a = p[0], b = p[1], c = p[2], e = p[3];
            // Four finite floats cannot overflow a double sum. NaN or either infinity
            // cannot produce a finite sum, including cancellation of opposite infinities.
            if (!Double.isFinite((double) a + b + c + e)) return FALLBACK;
            // Each multiply and each addition is monotone for these finite inputs. The
            // support point maximizes the same left-associative double expression as vanilla.
            double x = a < 0 ? x0 : x1;
            double y = b < 0 ? y0 : y1;
            double z = c < 0 ? z0 : z1;
            double d = (double) a * x + (double) b * y + (double) c * z + e;
            // Vanilla requires at least one strictly positive corner, not >= zero.
            if (d <= 0.0) return OUTSIDE;
        }
        return INSIDE;
    }

    private static boolean bounded(double value) {
        // Finite float coefficients times these coordinates cannot overflow a double.
        return Math.abs(value) <= COORD_LIMIT;
    }

    /** Only the controlled vanilla/Gore loader stack has known culler semantics. */
    public static boolean knownVanillaStack(Iterable<String> modIds) {
        boolean minecraft = false, gore = false;
        for (String id : modIds) {
            if ("minecraft".equals(id)) minecraft = true;
            else if ("gore_client".equals(id)) gore = true;
            else if (!"fabricloader".equals(id) && !"java".equals(id) && !"mixinextras".equals(id)) return false;
        }
        return minecraft && gore;
    }
}
