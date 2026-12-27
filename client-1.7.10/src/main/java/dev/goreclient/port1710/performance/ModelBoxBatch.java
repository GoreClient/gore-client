package dev.goreclient.port1710.performance;

import net.minecraft.client.render.model.Box;
import net.minecraft.client.render.vertex.Tesselator;

/** Stores each model part as one draw instead of one per face, as the 1.8.9 client does. Same vertices, same order. */
public final class ModelBoxBatch {
    private static final boolean ENABLED = !Boolean.getBoolean("gore1710.disableModelLists");
    private static Tesselator open;

    private ModelBoxBatch() {}

    public static void append(Box box, Tesselator vertices, float scale) {
        if (!ENABLED || box.getClass() != Box.class) {
            flush();
            box.compile(vertices, scale);
            return;
        }
        if (open == null) {
            vertices.begin();
            open = vertices;
        }
        try {
            box.compile(vertices, scale);
        } catch (RuntimeException | Error error) {
            flush();
            throw error;
        }
    }

    public static boolean isOpen(Tesselator vertices) { return open == vertices; }

    public static void flush() {
        Tesselator waiting = open;
        open = null;
        if (waiting != null) waiting.end();
    }
}
