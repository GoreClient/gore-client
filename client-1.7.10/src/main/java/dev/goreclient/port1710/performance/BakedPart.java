package dev.goreclient.port1710.performance;

import dev.goreclient.port1710.mixin.ModelBoxFaces;
import dev.goreclient.port1710.mixin.ModelFaceSide;
import net.minecraft.client.render.model.Box;
import net.minecraft.client.render.model.ModelPart;
import net.minecraft.client.render.model.Polygon;
import net.minecraft.client.render.model.Vertex;
import net.minecraft.util.math.Vec3d;

/**
 * 1.7.10 copy of the 1.8.9 class of the same name. One body part, worked out once: its different corners, which corner every vertex uses, the picture positions and the
 * side directions. Drawing it only turns the corners and copies the result in one go. The sums are the ones
 * the graphics card does per vertex for a display list.
 */
public final class BakedPart {
    /** Added to ModelPart. */
    public interface Holder {
        BakedPart gore$baked();
        void gore$baked(BakedPart part);
    }

    static final boolean ENABLED = !Boolean.getBoolean("gore1710.disableArmorMerge");
    private static final int V = 8;

    private final Box[] boxes;
    private final Polygon[] faces;
    private final Vertex[][] vertices;
    private final boolean[] flips;
    private final double[] corners;
    private final int[] corner;
    private final double[] normals;
    private final int[] uv;
    final int size;

    private BakedPart(Box[] boxes, Polygon[] faces, boolean[] flips) {
        this.boxes = boxes;
        this.faces = faces;
        this.flips = flips;
        vertices = new Vertex[faces.length][];
        corner = new int[faces.length * 4];
        normals = new double[faces.length * 4];
        uv = new int[faces.length * 8];
        size = faces.length * 4 * V;
        double[] found = new double[faces.length * 12];
        int count = 0;
        for (int f = 0; f < faces.length; f++) {
            Vertex[] four = vertices[f] = faces[f].vertices;
            for (int j = 0; j < 4; j++) {
                Vec3d p = four[j].pos;
                int c = 0;
                while (c < count && !(same(found[c * 3], p.x) && same(found[c * 3 + 1], p.y) && same(found[c * 3 + 2], p.z))) c++;
                if (c == count) {
                    found[c * 3] = p.x;
                    found[c * 3 + 1] = p.y;
                    found[c * 3 + 2] = p.z;
                    count++;
                }
                corner[f * 4 + j] = c * 3;
                uv[(f * 4 + j) * 2] = Float.floatToRawIntBits(four[j].u);
                uv[(f * 4 + j) * 2 + 1] = Float.floatToRawIntBits(four[j].v);
            }
            Vec3d a = four[0].pos, b = four[1].pos, c = four[2].pos;
            double ax = a.x - b.x, ay = a.y - b.y, az = a.z - b.z;
            double bx = c.x - b.x, by = c.y - b.y, bz = c.z - b.z;
            double nx = by * az - bz * ay, ny = bz * ax - bx * az, nz = bx * ay - by * ax;
            double length = Math.sqrt(nx * nx + ny * ny + nz * nz);
            normals[f * 4] = nx;
            normals[f * 4 + 1] = ny;
            normals[f * 4 + 2] = nz;
            normals[f * 4 + 3] = length < 1.0e-4 ? 0 : (flips[f] ? -1.0 : 1.0) / length;
        }
        corners = java.util.Arrays.copyOf(found, count * 3);
    }

    private static boolean same(double a, double b) { return Double.doubleToRawLongBits(a) == Double.doubleToRawLongBits(b); }

    /** The prepared part, made again when its boxes changed; null when it holds something other than plain boxes. */
    static BakedPart of(ModelPart part) {
        if (!ENABLED) return null;
        Holder holder = (Holder) part;
        BakedPart baked = holder.gore$baked();
        if (baked != null && baked.matches(part)) return baked;
        baked = make(part);
        holder.gore$baked(baked);
        return baked;
    }

    private static BakedPart make(ModelPart part) {
        int count = 0;
        for (int i = 0; i < part.boxes.size(); i++) count += ((ModelBoxFaces) part.boxes.get(i)).gore$getFaces().length;
        Box[] boxes = new Box[part.boxes.size()];
        Polygon[] faces = new Polygon[count];
        boolean[] flips = new boolean[count];
        int f = 0;
        for (int i = 0; i < boxes.length; i++) {
            boxes[i] = (Box) part.boxes.get(i);
            for (Polygon face : ((ModelBoxFaces) boxes[i]).gore$getFaces()) {
                if (face.getClass() != Polygon.class || face.vertices.length != 4) return null;
                flips[f] = ((ModelFaceSide) face).gore$flipsNormal();
                faces[f++] = face;
            }
        }
        return new BakedPart(boxes, faces, flips);
    }

    private boolean matches(ModelPart part) {
        if (part.boxes.size() != boxes.length) return false;
        for (int i = 0; i < boxes.length; i++) if (part.boxes.get(i) != boxes[i]) return false;
        for (int f = 0; f < faces.length; f++) {
            if (faces[f].vertices != vertices[f] || ((ModelFaceSide) faces[f]).gore$flipsNormal() != flips[f]) return false;
        }
        return true;
    }

    private int mesh = -1, epoch;

    /** Its number on the graphics card (see NativeParts), 0 when it cannot go there. */
    int mesh() {
        if (mesh < 0 || epoch != NativeParts.epoch) {
            epoch = NativeParts.epoch;
            int[] data = new int[corner.length * 6];
            for (int v = 0, o = 0; v < corner.length; v++, o += 6) {
                for (int i = 0; i < 3; i++) data[o + i] = Float.floatToRawIntBits((float) corners[corner[v] + i]);
                data[o + 3] = uv[v * 2];
                data[o + 4] = uv[v * 2 + 1];
                int n = v / 4 * 4;
                data[o + 5] = normalBytes((float) (normals[n] * normals[n + 3]), (float) (normals[n + 1] * normals[n + 3]), (float) (normals[n + 2] * normals[n + 3]));
            }
            mesh = NativeParts.mesh(data, faces.length);
        }
        return mesh;
    }

    /** Room write needs for the turned corners. */
    int numbers() { return corners.length; }

    /** Writes the turned part into out from position o; at is room for the turned corners, one per thread. */
    void write(int[] at, int[] out, int o, double ox, double oy, double oz, float scale, double tx, double ty, double tz, double m00,
            double m01, double m02, double m10, double m11, double m12, double m20, double m21, double m22, int color, int light) {
        for (int c = 0; c < corners.length; c += 3) {
            double px = corners[c], py = corners[c + 1], pz = corners[c + 2];
            at[c] = Float.floatToRawIntBits((float) (tx + scale * (m00 * px + m01 * py + m02 * pz) + ox));
            at[c + 1] = Float.floatToRawIntBits((float) (ty + scale * (m10 * px + m11 * py + m12 * pz) + oy));
            at[c + 2] = Float.floatToRawIntBits((float) (tz + scale * (m20 * px + m21 * py + m22 * pz) + oz));
        }
        for (int f = 0, v = 0; f < faces.length; f++) {
            double nx = normals[f * 4], ny = normals[f * 4 + 1], nz = normals[f * 4 + 2], factor = normals[f * 4 + 3];
            int normal = normalBytes((float) ((m00 * nx + m01 * ny + m02 * nz) * factor),
                    (float) ((m10 * nx + m11 * ny + m12 * nz) * factor), (float) ((m20 * nx + m21 * ny + m22 * nz) * factor));
            for (int j = 0; j < 4; j++, v++, o += V) {
                int c = corner[v];
                out[o] = at[c];
                out[o + 1] = at[c + 1];
                out[o + 2] = at[c + 2];
                out[o + 3] = uv[v * 2];
                out[o + 4] = uv[v * 2 + 1];
                out[o + 5] = normal;
                out[o + 6] = color;
                out[o + 7] = light;
            }
        }
    }

    private static int normalBytes(float x, float y, float z) { return component(x) | component(y) << 8 | component(z) << 16; }

    private static int component(float value) {
        if (!Float.isFinite(value)) return 0;
        if (value >= 1f) return 127;
        if (value <= -1f) return 129; // signed -127
        return (int) (value * 127f + (value < 0f ? -0.5f : 0.5f)) & 255;
    }
}
