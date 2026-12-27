package gg.gore.client.performance;

import net.minecraft.client.render.model.Box;
import net.minecraft.client.render.vertex.BufferBuilder;
import net.minecraft.client.render.vertex.DefaultVertexFormat;
import net.minecraft.client.render.vertex.Tesselator;
import org.lwjgl.opengl.GL11;

public final class ModelBoxBatch {
    private static final ThreadLocal<BufferBuilder> ACTIVE = new ThreadLocal<>();

    private ModelBoxBatch() {}

    public static void append(Box box, BufferBuilder vertices, float scale) {
        Tesselator tesselator = Tesselator.getInstance();
        if (vertices != tesselator.getBuffer()) {
            flush();
            box.compile(vertices, scale);
            return;
        }
        if (ACTIVE.get() == null) {
            vertices.begin(GL11.GL_QUADS, DefaultVertexFormat.ENTITY);
            ACTIVE.set(vertices);
        }
        try {
            box.compile(vertices, scale);
        } catch (RuntimeException | Error error) {
            flush();
            throw error;
        }
    }

    public static void flush() {
        if (ACTIVE.get() == null) return;
        ACTIVE.remove();
        Tesselator.getInstance().end();
    }

    public static boolean isActive(BufferBuilder vertices) {
        return ACTIVE.get() == vertices;
    }
}
