package gg.gore.client.performance;

import java.util.WeakHashMap;
import net.minecraft.client.render.model.Polygon;
import net.minecraft.client.render.model.Vertex;
import net.minecraft.util.math.Vec3d;

/** Render-owner CPU geometry only: no texture handles, animation or world references. */
final class EntityGeometry {
    private static final int MAX_FACES = 4096;
    private final WeakHashMap<Polygon, Face> faces = new WeakHashMap<>();

    Face get(Polygon face, boolean flip) {
        if (face.getClass() != Polygon.class || face.vertices.length != 4) return null;
        Face cached = faces.get(face);
        if (cached != null && cached.matches(face, flip)) return cached;
        if (faces.size() >= MAX_FACES) faces.clear();
        cached = new Face(face, flip);
        faces.put(face, cached);
        return cached;
    }

    static final class Face {
        final double[] xyz = new double[12];
        final float[] uv = new float[8];
        final boolean flip;
        final double nx, ny, nz, factor;

        Face(Polygon face, boolean flip) {
            this.flip = flip;
            for (int i = 0; i < 4; i++) {
                Vertex v = face.vertices[i];
                xyz[i * 3] = v.pos.x;
                xyz[i * 3 + 1] = v.pos.y;
                xyz[i * 3 + 2] = v.pos.z;
                uv[i * 2] = v.u;
                uv[i * 2 + 1] = v.v;
            }
            double ax = xyz[0] - xyz[3], ay = xyz[1] - xyz[4], az = xyz[2] - xyz[5];
            double bx = xyz[6] - xyz[3], by = xyz[7] - xyz[4], bz = xyz[8] - xyz[5];
            nx = by * az - bz * ay;
            ny = bz * ax - bx * az;
            nz = bx * ay - by * ax;
            double length = Math.sqrt(nx * nx + ny * ny + nz * nz);
            factor = length < 1.0e-4 ? 0 : (flip ? -1.0 : 1.0) / length;
        }

        boolean matches(Polygon face, boolean currentFlip) {
            if (flip != currentFlip || face.vertices.length != 4) return false;
            for (int i = 0; i < 4; i++) {
                Vertex v = face.vertices[i];
                Vec3d p = v.pos;
                if (!same(xyz[i * 3], p.x) || !same(xyz[i * 3 + 1], p.y) || !same(xyz[i * 3 + 2], p.z)
                        || Float.floatToRawIntBits(uv[i * 2]) != Float.floatToRawIntBits(v.u)
                        || Float.floatToRawIntBits(uv[i * 2 + 1]) != Float.floatToRawIntBits(v.v)) return false;
            }
            return true;
        }

        private static boolean same(double a, double b) {
            return Double.doubleToRawLongBits(a) == Double.doubleToRawLongBits(b);
        }
    }
}
