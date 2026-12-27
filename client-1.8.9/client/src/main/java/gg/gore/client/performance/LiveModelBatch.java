package gg.gore.client.performance;

import gg.gore.client.mixin.ModelBoxAccessor;
import gg.gore.client.mixin.ModelPolygonAccessor;
import gg.gore.client.mixin.ParticleBufferAccess;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import net.minecraft.client.render.model.Box;
import net.minecraft.client.render.model.Model;
import net.minecraft.client.render.model.ModelPart;
import net.minecraft.client.render.model.Polygon;
import net.minecraft.client.render.model.Vertex;
import net.minecraft.client.render.model.entity.PlayerModel;
import net.minecraft.client.render.vertex.BufferBuilder;
import net.minecraft.client.render.vertex.DefaultVertexFormat;
import net.minecraft.client.render.vertex.Tesselator;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.opengl.GL11;

/** A batch ends before the caller pops its model matrix or changes the skin or layer. */
public final class LiveModelBatch {
    private static final int MAX_BOXES = 32;
    private static final boolean RETAIN = enabled("p04RetainedGeometry");
    private static final boolean POSE = ModelRotationPackets.enabled();
    private static final boolean BULK = enabled("p04BulkEntity") && ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN;
    private static final EntityGeometry GEOMETRY = RETAIN ? new EntityGeometry() : null;
    private static final int[] QUAD = BULK ? new int[EntityVertexWriter.QUAD_INTS] : null;
    private static boolean allowed;
    private static PlayerModel joinedPlayer;
    private static BufferBuilder vertices;
    private static int boxes;

    private LiveModelBatch() {}

    private static boolean enabled(String key) {
        String property = "gore.performance." + key;
        return Boolean.getBoolean(property) && !Boolean.getBoolean(property + ".forceOff");
    }

    /**
     * F5 and freelook: keep vanilla's matrix/normal path and separate skin layers on the camera player's body and
     * armor. Other actors are batched.
     */
    public static boolean allows(net.minecraft.entity.Entity entity) {
        net.minecraft.client.Minecraft game = net.minecraft.client.Minecraft.getInstance();
        if (entity == game.player && entity != null && game.options.perspective != 0) return false;
        return (RenderOptions.Feature.MODELS.enabled() || RenderOptions.Feature.ENTITIES.enabled()) && !entity.isInvisible();
    }

    public static boolean setAllowed(boolean value) {
        boolean previous = allowed;
        allowed = value;
        return previous;
    }

    public static PlayerModel setJoinedPlayer(PlayerModel player) {
        PlayerModel previous = joinedPlayer;
        joinedPlayer = player;
        return previous;
    }

    public static boolean joinsSkin(Model model) {
        return model == joinedPlayer;
    }

    /** A part made of ordinary boxes only. */
    static boolean plain(ModelPart part) {
        if (part.getClass() != ModelPart.class || (part.children != null && !part.children.isEmpty()) || part.boxes.size() > 8) return false;
        for (int i = 0; i < part.boxes.size(); i++) if (part.boxes.get(i).getClass() != Box.class) return false;
        return true;
    }

    public static void draw(ModelPart part, float scale, boolean eligible) {
        if (!allowed || !eligible || part.getClass() != ModelPart.class ||
            (part.children != null && !part.children.isEmpty()) || part.boxes.size() > MAX_BOXES) {
            flush();
            part.render(scale);
            return;
        }
        if (part.invisible || !part.visible || part.boxes.isEmpty()) return;
        for (int i = 0; i < part.boxes.size(); i++) {
            if (part.boxes.get(i).getClass() != Box.class) {
                flush();
                part.render(scale);
                return;
            }
        }
        if (NativeParts.ON && vertices == null && NativeParts.draw(part, scale)) return;
        if (boxes + part.boxes.size() > MAX_BOXES) flush();
        if (vertices == null) {
            BufferBuilder target = Tesselator.getInstance().getBuffer();
            if (target.getClass() != BufferBuilder.class || !EntityVertexWriter.compatibleLayout(DefaultVertexFormat.ENTITY)) {
                part.render(scale);
                return;
            }
            target.begin(GL11.GL_QUADS, DefaultVertexFormat.ENTITY);
            vertices = target;
        }
        emit(part, scale);
        boxes += part.boxes.size();
    }

    private static void emit(ModelPart part, float scale) {
        double m00, m01, m02, m10, m11, m12, m20, m21, m22;
        ModelRotationPackets.Packet pose = POSE ? ModelRotationPackets.get(part.rotationX, part.rotationY, part.rotationZ) : null;
        if (pose != null) {
            m00 = pose.m00; m01 = pose.m01; m02 = pose.m02;
            m10 = pose.m10; m11 = pose.m11; m12 = pose.m12;
            m20 = pose.m20; m21 = pose.m21; m22 = pose.m22;
        } else {
            double sx = sine(part.rotationX), cx = cosine(part.rotationX);
            double sy = sine(part.rotationY), cy = cosine(part.rotationY);
            double sz = sine(part.rotationZ), cz = cosine(part.rotationZ);
            // Vanilla multiplies Z, then Y, then X rotations into the model matrix.
            m00 = cz * cy; m01 = cz * sy * sx - sz * cx; m02 = cz * sy * cx + sz * sx;
            m10 = sz * cy; m11 = sz * sy * sx + cz * cx; m12 = sz * sy * cx - cz * sx;
            m20 = -sy; m21 = cy * sx; m22 = cy * cx;
        }
        double tx = part.translateX + part.x * scale;
        double ty = part.translateY + part.y * scale;
        double tz = part.translateZ + part.z * scale;
        BakedPart baked = checking ? null : BakedPart.of(part);
        if (baked != null && vertices.getClass() == BufferBuilder.class) {
            if (used + baked.size > WAITING.length) commit();
            if (baked.size <= WAITING.length) {
                ParticleBufferAccess offset = (ParticleBufferAccess) vertices;
                baked.write(BakedPart.moved, WAITING, used, offset.gore$p05OffsetX(), offset.gore$p05OffsetY(), offset.gore$p05OffsetZ(),
                        scale, tx, ty, tz, m00, m01, m02, m10, m11, m12, m20, m21, m22, EntityVertexWriter.INTS, 0, 0);
                used += baked.size;
                if (BakedPart.VERIFY) check(part, scale, used - baked.size, baked.size);
                return;
            }
        }
        if (!checking) commit();
        for (int i = 0; i < part.boxes.size(); i++) {
            Box box = part.boxes.get(i);
            for (Polygon face : ((ModelBoxAccessor) box).gore$getFaces()) {
                boolean flip = ((ModelPolygonAccessor) face).gore$flipsNormal();
                EntityGeometry.Face retained = RETAIN ? GEOMETRY.get(face, flip) : null;
                double nx, ny, nz, factor;
                if (retained != null) {
                    nx = retained.nx; ny = retained.ny; nz = retained.nz; factor = retained.factor;
                } else {
                    Vec3d a = face.vertices[0].pos, b = face.vertices[1].pos, c = face.vertices[2].pos;
                    double ax = a.x - b.x, ay = a.y - b.y, az = a.z - b.z;
                    double bx = c.x - b.x, by = c.y - b.y, bz = c.z - b.z;
                    nx = by * az - bz * ay; ny = bz * ax - bx * az; nz = bx * ay - by * ax;
                    double length = Math.sqrt(nx * nx + ny * ny + nz * nz);
                    factor = length < 1.0e-4 ? 0 : (flip ? -1.0 : 1.0) / length;
                }
                float normalX = (float) ((m00 * nx + m01 * ny + m02 * nz) * factor);
                float normalY = (float) ((m10 * nx + m11 * ny + m12 * nz) * factor);
                float normalZ = (float) ((m20 * nx + m21 * ny + m22 * nz) * factor);
                int normalBytes = EntityVertexWriter.normalBytes(normalX, normalY, normalZ);
                ParticleBufferAccess access = null;
                IntBuffer ints = null;
                int base = 0;
                if (BULK && face.vertices.length == 4 && vertices.getClass() == BufferBuilder.class && EntityVertexWriter.compatible(vertices)) {
                    ParticleBufferAccess candidate = (ParticleBufferAccess) vertices;
                    if (candidate.gore$p05Building() && !candidate.gore$p05Uncolored() && candidate.gore$p05ElementIndex() == 0
                            && EntityVertexWriter.fits(vertices, candidate.gore$p05Ints())) {
                        access = candidate;
                        ints = access.gore$p05Ints();
                        base = vertices.getVertexCount() * EntityVertexWriter.INTS;
                    }
                }
                for (int j = 0; j < face.vertices.length; j++) {
                    Vertex vertex = face.vertices[j];
                    double px = retained == null ? vertex.pos.x : retained.xyz[j * 3];
                    double py = retained == null ? vertex.pos.y : retained.xyz[j * 3 + 1];
                    double pz = retained == null ? vertex.pos.z : retained.xyz[j * 3 + 2];
                    float u = retained == null ? vertex.u : retained.uv[j * 2];
                    float v = retained == null ? vertex.v : retained.uv[j * 2 + 1];
                    double x = tx + scale * (m00 * px + m01 * py + m02 * pz);
                    double y = ty + scale * (m10 * px + m11 * py + m12 * pz);
                    double z = tz + scale * (m20 * px + m21 * py + m22 * pz);
                    if (access != null) {
                        EntityVertexWriter.pack(QUAD, j, ints.get(base + j * EntityVertexWriter.INTS + 5),
                                x, y, z, u, v, normalBytes,
                                access.gore$p05OffsetX(), access.gore$p05OffsetY(), access.gore$p05OffsetZ());
                    } else {
                        vertices.vertex(x, y, z).texture(u, v).normal(normalX, normalY, normalZ);
                        EntityVertexWriter.correctNormal(vertices, normalBytes);
                        vertices.nextVertex();
                    }
                }
                if (access != null) EntityVertexWriter.append(vertices, ints, QUAD);
            }
        }
    }

    /** Finished parts wait here, so a whole player layer goes to the buffer in one copy. */
    private static final int[] WAITING = new int[MAX_BOXES * 24 * EntityVertexWriter.INTS];
    private static int used;

    private static void commit() {
        if (used == 0) return;
        BulkVertices.append(vertices, WAITING, used, EntityVertexWriter.INTS);
        used = 0;
    }

    private static boolean checking;
    private static BufferBuilder slow;
    private static long compared, different;

    /** Test only: draws the same part vertex by vertex into another buffer and compares every number. */
    private static void check(ModelPart part, float scale, int from, int size) {
        BufferBuilder real = vertices;
        if (slow == null) slow = new BufferBuilder(65536);
        slow.begin(GL11.GL_QUADS, DefaultVertexFormat.ENTITY);
        vertices = slow;
        checking = true;
        try { emit(part, scale); } finally { vertices = real; checking = false; }
        int count = slow.getVertexCount();
        slow.end();
        IntBuffer b = ((ParticleBufferAccess) slow).gore$p05Ints();
        if (count * 6 != size) different++;
        else for (int i = 0; i < size; i++) {
            int mask = i % 6 == 5 ? 0xffffff : -1;
            if ((WAITING[from + i] & mask) != (b.get(i) & mask)) { different++; break; }
        }
        if (++compared % 200000 == 0) System.out.println("Gore baked parts: compared " + compared + ", different " + different);
    }

    private static double sine(float angle) { return angle == 0.0f ? angle : Math.sin(angle); }

    private static double cosine(float angle) { return angle == 0.0f ? 1.0 : Math.cos(angle); }

    public static void flush() {
        if (vertices == null) return;
        commit();
        vertices = null;
        boxes = 0;
        Tesselator.getInstance().end();
    }
}
