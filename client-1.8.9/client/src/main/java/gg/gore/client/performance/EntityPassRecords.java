package gg.gore.client.performance;

import java.lang.ref.WeakReference;
import net.minecraft.client.render.model.Model;
import net.minecraft.client.render.model.entity.PlayerModel;
import net.minecraft.entity.Entity;

/** Render-owner retained metadata. Only class eligibility is stable; all visual state remains live. */
public final class EntityPassRecords {
    private static final boolean ENABLED = Boolean.getBoolean("gore.performance.p04EntityRecords")
            && !Boolean.getBoolean("gore.performance.p04EntityRecords.forceOff");
    private static final int SIZE = 1024;
    private static final Record[] RECORDS = ENABLED ? new Record[SIZE] : null;
    private static WeakReference<Object> world = new WeakReference<>(null);
    private static long hits, misses;
    private EntityPassRecords() {}

    public static boolean isPlayerModel(Object renderer, Model model, Entity entity) {
        if (!ENABLED) return model.getClass() == PlayerModel.class;
        return lookup(renderer, model, entity, entity.world);
    }

    static boolean lookup(Object renderer, Model model, Entity entity, Object currentWorld) {
        if (world.get() != currentWorld) {
            java.util.Arrays.fill(RECORDS, null);
            world = new WeakReference<>(currentWorld);
        }
        int slot = (System.identityHashCode(entity) * 31 + System.identityHashCode(model)) & (SIZE - 1);
        Record r = RECORDS[slot];
        if (r != null && r.entity.get() == entity && r.model.get() == model && r.renderer.get() == renderer) {
            hits++;
            return r.player;
        }
        misses++;
        r = new Record(entity, model, renderer);
        RECORDS[slot] = r;
        return r.player;
    }

    public static long hits() { return hits; }
    public static long misses() { return misses; }

    private static final class Record {
        final WeakReference<Entity> entity;
        final WeakReference<Model> model;
        final WeakReference<Object> renderer;
        final boolean player;
        Record(Entity entity, Model model, Object renderer) {
            this.entity = new WeakReference<>(entity); this.model = new WeakReference<>(model);
            this.renderer = new WeakReference<>(renderer);
            player = model.getClass() == PlayerModel.class;
        }
    }
}
