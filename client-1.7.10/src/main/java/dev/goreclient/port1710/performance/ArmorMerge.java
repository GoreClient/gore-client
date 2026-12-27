package dev.goreclient.port1710.performance;

import dev.goreclient.port1710.studio.StudioVisuals;
import dev.goreclient.port1710.mixin.BlockItemBlock;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.render.entity.LivingEntityRenderer;
import net.minecraft.client.render.model.Box;
import net.minecraft.client.render.model.Model;
import net.minecraft.client.render.model.ModelPart;
import net.minecraft.client.render.model.entity.HumanoidModel;
import net.minecraft.client.render.platform.GLX;
import net.minecraft.entity.living.LivingEntity;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.PotionItem;
import net.minecraft.client.resource.Identifier;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL12;

/**
 * 1.7.10 copy of the 1.8.9 class of the same name.
 * Everyone wearing the same armour picture is drawn together. Vanilla draws every piece of every player on its own, and
 * an enchanted piece three times. The pieces of all players are collected while the players are drawn, already turned to
 * where the camera sees them, and drawn after the last player: one draw per picture and one for all enchantment glow.
 * Name tags wait until after that, because their dark plate has to lie over the armour behind it.
 *
 * Left out, so drawn the old way: hurt, dying and small players, changed models, and anyone
 * holding something see-through, because the armour behind it has to be there first.
 */
public final class ArmorMerge {
    private static final boolean ENABLED = !Boolean.getBoolean("gore1710.disableArmorMerge")
            && ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN;
    private static final int INTS = 8, BYTES = INTS * 4;

    private static final class Pile {
        Identifier picture;
        int[] data = new int[4096];
        int used;
        int start;
        /** Where the two glow pictures sit on each vertex, four numbers each, and which vertices glow (first, count). */
        int[] glow = new int[0], glowing = new int[64];
        int glows;
        /** For NativeParts instead of all that: which parts, and how many. */
        int[] list = new int[128];
        int parts;

        void add(int part, int mesh) {
            if (parts * 2 == list.length) list = java.util.Arrays.copyOf(list, parts * 4);
            list[parts * 2] = part;
            list[parts++ * 2 + 1] = mesh;
        }

        void room(int more) {
            if (used + more <= data.length) return;
            ArmorWriter.finish(); // nobody may still be writing into the old one
            data = java.util.Arrays.copyOf(data, Math.max(data.length * 2, used + more));
        }
    }

    /** Added to the renderer, whose own method is not public. */
    public interface LaterName { void gore1710$name(LivingEntity subject, double x, double y, double z); }

    private static final class Name {
        LivingEntityRenderer renderer;
        LivingEntity subject;
        double x, y, z;
        float lightU, lightV;
    }

    private static final List<Pile> PILES = new ArrayList<>();
    private static int piles;
    /** The enchanted parts of all pictures, for NativeParts. */
    private static final Pile GLOW = new Pile();
    private static final NativeParts PARTS_ON_CARD = new NativeParts();
    private static final List<Name> NAMES = new ArrayList<>();
    private static int names;

    private static boolean collecting, replaying;
    private static float lightU, lightV;
    private static Identifier picture;
    private static int color = -1;

    private static final FloatBuffer MATRIX = ByteBuffer.allocateDirect(64).order(ByteOrder.nativeOrder()).asFloatBuffer();
    private static boolean placed, uniform;
    private static double a00, a01, a02, a10, a11, a12, a20, a21, a22, size, atX, atY, atZ;

    private static final BakedPart[] BAKED = new BakedPart[7];
    private static Pile last;
    private static Model lastModel;
    private static int lastFrom, lastTo;
    private static ByteBuffer upload = ByteBuffer.allocateDirect(1 << 18).order(ByteOrder.nativeOrder());
    private static IntBuffer first = ints(64), count = ints(64);
    private static int buffer;

    private ArmorMerge() {}

    /** Before the first entity of the world is drawn. */
    public static void begin(float delta) {
        collecting = ENABLED;
        ArmorWriter.begin();
        piles = names = 0;
        GLOW.parts = 0;
        if (NativeParts.ON) {
            NativeParts.frame();
            PARTS_ON_CARD.begin();
            PlayerCrowd.begin(delta);
            GroundShadows.begin();
        }
        last = null;
        lastModel = null;
    }

    /** The light as the graphics card gets it with a part. */
    static int lightNow() { return (int) lightU & 0xffff | (int) lightV << 16; }

    public static void light(float u, float v) { lightU = u; lightV = v; }

    public static void picture(Identifier id) { picture = id; }

    public static void color(float r, float g, float b, float a) { color = pack(r, g, b, a); }

    /** A new wearer: the place has to be read again. */
    public static void wearer() { placed = false; last = null; lastModel = null; }

    private static int pack(float r, float g, float b, float a) { return part(r) | part(g) << 8 | part(b) << 16 | part(a) << 24; }

    private static int part(float v) { return v <= 0f ? 0 : v >= 1f ? 255 : (int) (v * 255f + 0.5f); }

    private static boolean seeThrough(ItemStack held) {
        if (held == null) return false;
        Item item = held.getItem();
        return item instanceof PotionItem || item instanceof BlockItem && ((BlockItemBlock) item).gore1710$block().getRenderLayer() == 1;
    }

    /** Whether the next piece of this player can wait for the others. */
    public static boolean canTake(Model any, LivingEntity wearer) {
        if (!collecting || picture == null || any == null || any.getClass() != HumanoidModel.class || !(wearer instanceof PlayerEntity)
                || (wearer.damagedTimer > 0 || seeThrough(wearer.getDisplayItemInHand())) && !PlayerCrowd.Check.on() || wearer.deathTicks > 0) return false;
        HumanoidModel model = (HumanoidModel) any;
        if (model.isBaby || wearer.isBaby()) return false;
        ModelPart[] parts = parts(model);
        for (int i = 0; i < parts.length; i++) if (!plain(parts[i]) || (BAKED[i] = BakedPart.of(parts[i])) == null || NativeParts.ON && BAKED[i].size > 0 && BAKED[i].mesh() == 0) return false;
        if (!placed) place();
        return uniform;
    }

    private static final ModelPart[] PARTS = new ModelPart[7];

    private static ModelPart[] parts(HumanoidModel model) {
        PARTS[0] = model.head; PARTS[1] = model.body; PARTS[2] = model.rightArm; PARTS[3] = model.leftArm;
        PARTS[4] = model.rightLeg; PARTS[5] = model.leftLeg; PARTS[6] = model.hat;
        return PARTS;
    }

    static boolean plain(ModelPart part) {
        if (part.getClass() != ModelPart.class || part.children != null && !part.children.isEmpty() || part.boxes.size() > 8) return false;
        for (int i = 0; i < part.boxes.size(); i++) if (part.boxes.get(i).getClass() != Box.class) return false;
        return true;
    }

    /** Takes one armour piece, or the dyed leather's second picture. Only after canTake said yes. */
    public static void take(Model any, LivingEntity wearer, float movement, float distance, float age, float yaw, float pitch, float scale) {
        if (PlayerCrowd.Check.on()) {
            PlayerCrowd.Check.model(any, movement, distance, age, yaw, pitch, scale, picture, color);
            return;
        }
        last = null;
        lastModel = null;
        HumanoidModel model = (HumanoidModel) any;
        model.setupAnimation(movement, distance, age, yaw, pitch, scale, wearer);
        ModelPart[] parts = parts(model);
        int total = 0;
        for (int i = 0; i < parts.length; i++) {
            if (parts[i].invisible || !parts[i].visible || parts[i].boxes.isEmpty()) BAKED[i] = null;
            else total += BAKED[i].size;
        }
        if (total == 0) return;
        double x0 = atX, y0 = atY, z0 = atZ;
        int light = (int) lightU & 0xffff | (int) lightV << 16;
        Pile pile = pile(picture);
        if (NativeParts.ON) {
            lastFrom = pile.parts;
            for (int i = 0; i < parts.length; i++) if (BAKED[i] != null) place(pile, BAKED[i], parts[i], scale, x0, y0, z0, light);
            lastTo = pile.parts;
            last = pile;
            lastModel = any;
            return;
        }
        pile.room(total);
        int used = lastFrom = pile.used;
        for (int i = 0; i < parts.length; i++) {
            BakedPart baked = BAKED[i];
            if (baked == null) continue;
            ModelPart part = parts[i];
            ArmorWriter.part(baked, pile.data, used, color, light, part.rotationX, part.rotationY, part.rotationZ,
                    part.translateX + part.x * scale, part.translateY + part.y * scale, part.translateZ + part.z * scale, scale,
                    size, x0, y0, z0, a00, a01, a02, a10, a11, a12, a20, a21, a22);
            used += baked.size;
        }
        last = pile;
        lastModel = any;
        pile.used = lastTo = used;
    }

    /** Where one part is, for the graphics card: the same sums as ArmorWriter's, without going through the corners. */
    private static void place(Pile pile, BakedPart baked, ModelPart part, float scale, double x0, double y0, double z0, int light) {
        double sx = sine(part.rotationX), cx = cosine(part.rotationX), sy = sine(part.rotationY), cy = cosine(part.rotationY),
                sz = sine(part.rotationZ), cz = cosine(part.rotationZ), s = scale * size;
        double m00 = cz * cy, m01 = cz * sy * sx - sz * cx, m02 = cz * sy * cx + sz * sx,
                m10 = sz * cy, m11 = sz * sy * sx + cz * cx, m12 = sz * sy * cx - cz * sx, m20 = -sy, m21 = cy * sx, m22 = cy * cx;
        double tx = (part.translateX + part.x * scale) * size, ty = (part.translateY + part.y * scale) * size, tz = (part.translateZ + part.z * scale) * size;
        pile.add(PARTS_ON_CARD.add(
                s * (a00 * m00 + a01 * m10 + a02 * m20), s * (a00 * m01 + a01 * m11 + a02 * m21), s * (a00 * m02 + a01 * m12 + a02 * m22), x0 + a00 * tx + a01 * ty + a02 * tz,
                s * (a10 * m00 + a11 * m10 + a12 * m20), s * (a10 * m01 + a11 * m11 + a12 * m21), s * (a10 * m02 + a11 * m12 + a12 * m22), y0 + a10 * tx + a11 * ty + a12 * tz,
                s * (a20 * m00 + a21 * m10 + a22 * m20), s * (a20 * m01 + a21 * m11 + a22 * m21), s * (a20 * m02 + a21 * m12 + a22 * m22), z0 + a20 * tx + a21 * ty + a22 * tz,
                color, light), baked.mesh());
    }

    private static double sine(float angle) { return angle == 0f ? 0.0 : Math.sin(angle); }

    private static double cosine(float angle) { return angle == 0f ? 1.0 : Math.cos(angle); }

    /** Takes the glow of the piece taken just before; false when that piece was drawn the usual way. */
    public static boolean glint(Model model, float time) {
        if (PlayerCrowd.Check.on()) {
            PlayerCrowd.Check.glow(time);
            return true;
        }
        if (last == null || lastModel != model) return false;
        Pile pile = last;
        if (NativeParts.ON) {
            for (int i = lastFrom; i < lastTo; i++) {
                PARTS_ON_CARD.time(pile.list[i * 2], time);
                GLOW.add(pile.list[i * 2], pile.list[i * 2 + 1]);
            }
            return true;
        }
        int from = lastFrom / INTS, to = lastTo / INTS;
        if (pile.glow.length < to * 4) {
            ArmorWriter.finish();
            pile.glow = java.util.Arrays.copyOf(pile.glow, Math.max(pile.glow.length * 2, pile.data.length / 2));
        }
        ArmorWriter.glow(pile.data, pile.glow, lastFrom, lastTo, time);
        int g = pile.glows * 2;
        if (g > 0 && pile.glowing[g - 2] + pile.glowing[g - 1] == from) pile.glowing[g - 1] = to - pile.glowing[g - 2];
        else {
            if (g == pile.glowing.length) pile.glowing = java.util.Arrays.copyOf(pile.glowing, g * 2);
            pile.glowing[g] = from;
            pile.glowing[g + 1] = to - from;
            pile.glows++;
        }
        return true;
    }

    /** Keeps a player's name tag for after the armour. */
    public static boolean name(LivingEntityRenderer renderer, LivingEntity subject, double x, double y, double z) {
        if (!collecting || replaying || !(subject instanceof PlayerEntity)) return false;
        if (names == NAMES.size()) NAMES.add(new Name());
        Name name = NAMES.get(names++);
        name.renderer = renderer;
        name.subject = subject;
        name.x = x;
        name.y = y;
        name.z = z;
        name.lightU = lightU;
        name.lightV = lightV;
        return true;
    }

    private static Pile pile(Identifier id) {
        for (int i = 0; i < piles; i++) if (PILES.get(i).picture.equals(id)) return PILES.get(i);
        if (piles == PILES.size()) PILES.add(new Pile());
        Pile pile = PILES.get(piles++);
        pile.picture = id;
        pile.used = pile.glows = pile.parts = 0;
        return pile;
    }

    private static void place() {
        placed = true;
        MATRIX.clear();
        GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, MATRIX);
        FloatBuffer m = MATRIX;
        double x = length(m.get(0), m.get(1), m.get(2)), y = length(m.get(4), m.get(5), m.get(6)), z = length(m.get(8), m.get(9), m.get(10));
        size = x;
        uniform = x > 1.0e-4 && Math.abs(x - y) < x * 1.0e-4 && Math.abs(x - z) < x * 1.0e-4;
        a00 = m.get(0) / x; a10 = m.get(1) / x; a20 = m.get(2) / x;
        a01 = m.get(4) / x; a11 = m.get(5) / x; a21 = m.get(6) / x;
        a02 = m.get(8) / x; a12 = m.get(9) / x; a22 = m.get(10) / x;
        atX = m.get(12); atY = m.get(13); atZ = m.get(14);
    }

    private static double length(double x, double y, double z) { return Math.sqrt(x * x + y * y + z * z); }

    /** After the last entity: the armour, its glow, then the name tags. */
    public static void finish() {
        if (!collecting) return;
        if (NativeParts.ON) {
            PlayerCrowd.finish();
            GroundShadows.finish();
        }
        collecting = false;
        last = null;
        lastModel = null;
        if (piles > 0) draw();
        if (names > 0) {
            replaying = true;
            try {
                for (int i = 0; i < names; i++) {
                    Name name = NAMES.get(i);
                    GLX.multiTexCoord2f(GLX.GL_TEXTURE1, name.lightU, name.lightV);
                    ((LaterName) name.renderer).gore1710$name(name.subject, name.x, name.y, name.z);
                }
            } finally {
                replaying = false;
                for (int i = 0; i < names; i++) { NAMES.get(i).subject = null; NAMES.get(i).renderer = null; }
                names = 0;
            }
        }
    }

    /** The same picture as draw(), but the graphics card turns the parts. */
    private static void drawNative() {
        if (PARTS_ON_CARD.count() == 0) return;
        PARTS_ON_CARD.send();
        GL11.glPushMatrix();
        GL11.glLoadIdentity();
        GL11.glDisable(GL11.GL_CULL_FACE);
        GL11.glEnable(GL12.GL_RESCALE_NORMAL);
        GL11.glEnable(GL11.GL_ALPHA_TEST);
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glEnable(GL11.GL_LIGHTING);
        GL11.glDepthMask(true);
        GL11.glDepthFunc(GL11.GL_LEQUAL);
        try {
            for (int i = 0; i < piles; i++) {
                Pile pile = PILES.get(i);
                if (pile.parts == 0) continue;
                Minecraft.getInstance().getTextureManager().bind(pile.picture);
                NativeParts.draw(pile.list, pile.parts, 1);
            }
            if (GLOW.parts > 0) drawGlow(GLOW.list, GLOW.parts);
        } finally {
            GL11.glColor4f(1f, 1f, 1f, 1f);
            GL11.glDisable(GL12.GL_RESCALE_NORMAL);
            GL11.glEnable(GL11.GL_CULL_FACE);
            GL11.glPopMatrix();
        }
    }

    /** The enchantment glow over parts that are drawn already. */
    static void drawGlow(int[] list, int parts) {
        startGlow();
        for (int pass = 0; pass < 2; pass++) NativeParts.draw(list, parts, 2 + pass);
        endGlow();
    }

    static void startGlow() {
        Minecraft.getInstance().getTextureManager().bind(StudioVisuals.GLINT);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glDepthFunc(GL11.GL_EQUAL);
        GL11.glDepthMask(false);
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glBlendFunc(GL11.GL_SRC_COLOR, GL11.GL_ONE);
        int tint = StudioVisuals.armorGlint();
        GL11.glColor4f((tint & 255) / 255f, (tint >> 8 & 255) / 255f, (tint >> 16 & 255) / 255f, (tint >>> 24) / 255f);
    }

    static void endGlow() {
        GL11.glEnable(GL11.GL_LIGHTING);
        GL11.glDepthMask(true);
        GL11.glDepthFunc(GL11.GL_LEQUAL);
        GL11.glDisable(GL11.GL_BLEND);
    }

    private static void draw() {
        if (NativeParts.ON) {
            drawNative();
            return;
        }
        int total = 0, glows = 0;
        for (int i = 0; i < piles; i++) {
            Pile pile = PILES.get(i);
            pile.start = total / INTS;
            total += pile.used;
            glows += pile.glows;
        }
        if (total == 0) return;
        ArmorWriter.finish();
        // The pieces, then the glow positions of the same vertices, half as many numbers.
        int bytes = total * 4 + (glows > 0 ? total * 2 : 0);
        if (upload.capacity() < bytes) upload = ByteBuffer.allocateDirect(Math.max(upload.capacity() * 2, bytes)).order(ByteOrder.nativeOrder());
        upload.clear();
        IntBuffer ints = upload.asIntBuffer();
        for (int i = 0; i < piles; i++) ints.put(PILES.get(i).data, 0, PILES.get(i).used);
        if (glows > 0) {
            if (first.capacity() < glows) {
                first = ints(glows * 2);
                count = ints(glows * 2);
            }
            first.clear();
            count.clear();
            for (int i = 0; i < piles; i++) {
                Pile pile = PILES.get(i);
                if (pile.glows == 0) continue;
                ints.position(total + pile.start * 4);
                ints.put(pile.glow, 0, Math.min(pile.glow.length, pile.used / 2));
                for (int g = 0; g < pile.glows; g++) {
                    first.put(pile.start + pile.glowing[g * 2]);
                    count.put(pile.glowing[g * 2 + 1]);
                }
            }
            first.flip();
            count.flip();
        }
        upload.limit(bytes);
        if (buffer == 0) buffer = GL15.glGenBuffers();

        GL11.glPushMatrix();
        GL11.glLoadIdentity();
        GL11.glDisable(GL11.GL_CULL_FACE);
        GL11.glEnable(GL12.GL_RESCALE_NORMAL);
        GL11.glEnable(GL11.GL_ALPHA_TEST);
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glEnable(GL11.GL_LIGHTING);
        GL11.glDepthMask(true);
        GL11.glDepthFunc(GL11.GL_LEQUAL);
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, buffer);
        GL15.glBufferData(GL15.GL_ARRAY_BUFFER, upload, GL15.GL_STREAM_DRAW);
        GL11.glVertexPointer(3, GL11.GL_FLOAT, BYTES, 0L);
        GL11.glEnableClientState(GL11.GL_VERTEX_ARRAY);
        GL11.glTexCoordPointer(2, GL11.GL_FLOAT, BYTES, 12L);
        GL11.glEnableClientState(GL11.GL_TEXTURE_COORD_ARRAY);
        GL11.glNormalPointer(GL11.GL_BYTE, BYTES, 20L);
        GL11.glEnableClientState(GL11.GL_NORMAL_ARRAY);
        GL11.glColorPointer(4, GL11.GL_UNSIGNED_BYTE, BYTES, 24L);
        GL11.glEnableClientState(GL11.GL_COLOR_ARRAY);
        GLX.clientActiveTexture(GLX.GL_TEXTURE1);
        GL11.glTexCoordPointer(2, GL11.GL_SHORT, BYTES, 28L);
        GL11.glEnableClientState(GL11.GL_TEXTURE_COORD_ARRAY);
        GLX.clientActiveTexture(GLX.GL_TEXTURE0);
        try {
            for (int i = 0; i < piles; i++) {
                Pile pile = PILES.get(i);
                Minecraft.getInstance().getTextureManager().bind(pile.picture);
                GL11.glDrawArrays(GL11.GL_QUADS, pile.start, pile.used / INTS);
            }
            if (glows > 0) {
                Minecraft.getInstance().getTextureManager().bind(StudioVisuals.GLINT);
                GL11.glEnable(GL11.GL_BLEND);
                GL11.glDepthFunc(GL11.GL_EQUAL);
                GL11.glDepthMask(false);
                GL11.glDisable(GL11.GL_LIGHTING);
                GL11.glBlendFunc(GL11.GL_SRC_COLOR, GL11.GL_ONE);
                GL11.glDisableClientState(GL11.GL_COLOR_ARRAY);
                GL11.glDisableClientState(GL11.GL_NORMAL_ARRAY);
                int tint = StudioVisuals.armorGlint();
                GL11.glColor4f((tint & 255) / 255f, (tint >> 8 & 255) / 255f, (tint >> 16 & 255) / 255f, (tint >>> 24) / 255f);
                for (int pass = 0; pass < 2; pass++) {
                    GL11.glTexCoordPointer(2, GL11.GL_FLOAT, 16, total * 4L + pass * 8L);
                    GL14.glMultiDrawArrays(GL11.GL_QUADS, first, count);
                }
                GL11.glEnable(GL11.GL_LIGHTING);
                GL11.glDepthMask(true);
                GL11.glDepthFunc(GL11.GL_LEQUAL);
                GL11.glDisable(GL11.GL_BLEND);
            }
        } finally {
            GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, 0);
            GLX.clientActiveTexture(GLX.GL_TEXTURE1);
            GL11.glDisableClientState(GL11.GL_TEXTURE_COORD_ARRAY);
            GLX.clientActiveTexture(GLX.GL_TEXTURE0);
            GL11.glDisableClientState(GL11.GL_COLOR_ARRAY);
            GL11.glDisableClientState(GL11.GL_NORMAL_ARRAY);
            GL11.glDisableClientState(GL11.GL_TEXTURE_COORD_ARRAY);
            GL11.glDisableClientState(GL11.GL_VERTEX_ARRAY);
            // A colour array leaves the current colour unknown.
            GL11.glColor4f(1f, 1f, 1f, 1f);
            GL11.glDisable(GL12.GL_RESCALE_NORMAL);
            GL11.glEnable(GL11.GL_CULL_FACE);
            GL11.glPopMatrix();
            upload.clear();
        }
    }

    private static IntBuffer ints(int size) { return ByteBuffer.allocateDirect(size * 4).order(ByteOrder.nativeOrder()).asIntBuffer(); }
}
