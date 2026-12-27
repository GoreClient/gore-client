package gg.gore.client.performance;

import java.util.WeakHashMap;
import net.minecraft.client.render.model.Polygon;
import net.minecraft.client.render.model.Vertex;
import net.minecraft.client.render.vertex.BufferBuilder;
import net.minecraft.util.math.Vec3d;

/** Static CPU data only; vanilla display-list ownership and animated matrix transforms stay unchanged. */
public final class StaticPartCache {
    private static final boolean ENABLED = Boolean.getBoolean("gore.performance.p04StaticParts")
            && !Boolean.getBoolean("gore.performance.p04StaticParts.forceOff");
    private static final WeakHashMap<Polygon, Entry> CACHE = ENABLED ? new WeakHashMap<>() : null;
    private StaticPartCache() {}

    public static boolean enabled() { return ENABLED; }

    public static boolean append(Polygon p, boolean flip, float scale, BufferBuilder buffer) {
        if (!ENABLED || !ModelBoxBatch.isActive(buffer) || p.getClass() != Polygon.class || p.vertices.length != 4) return false;
        for (Vertex vertex : p.vertices) {
            if (vertex == null || vertex.getClass() != Vertex.class || vertex.pos == null || vertex.pos.getClass() != Vec3d.class) return false;
        }
        Entry e = CACHE.get(p);
        if (e == null || !e.face.matches(p, flip) || Float.floatToRawIntBits(e.scale) != Float.floatToRawIntBits(scale)) {
            if (CACHE.size() >= 4096) CACHE.clear();
            e = new Entry(p, flip, scale);
            CACHE.put(p, e);
        }
        e.append(buffer);
        return true;
    }

    static final class Entry {
        final EntityGeometry.Face face;
        final float scale, nx, ny, nz;
        final double[] scaled = new double[12];
        Entry(Polygon p, boolean flip, float scale) {
            this.face = new EntityGeometry.Face(p, flip);
            this.scale = scale;
            Vec3d a = p.vertices[1].pos.subtractFrom(p.vertices[0].pos);
            Vec3d b = p.vertices[1].pos.subtractFrom(p.vertices[2].pos);
            Vec3d n = b.cross(a).normalize();
            nx = flip ? -(float)n.x : (float)n.x;
            ny = flip ? -(float)n.y : (float)n.y;
            nz = flip ? -(float)n.z : (float)n.z;
            for (int i=0;i<12;i++) scaled[i]=face.xyz[i]*scale;
        }
        void append(BufferBuilder buffer) {
            for(int i=0;i<4;i++) {
                int j=i*3;
                buffer.vertex(scaled[j],scaled[j+1],scaled[j+2])
                    .texture(face.uv[i*2],face.uv[i*2+1]).normal(nx,ny,nz).nextVertex();
            }
        }
    }
}
