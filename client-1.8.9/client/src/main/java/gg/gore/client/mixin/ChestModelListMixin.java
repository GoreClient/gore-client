package gg.gore.client.mixin;

import gg.gore.client.performance.PipelineTrial;
import net.minecraft.client.render.model.ModelPart;
import net.minecraft.client.render.model.block.entity.ChestModel;
import net.minecraft.client.render.model.block.entity.LargeChestModel;
import org.lwjgl.opengl.GL11;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ChestModel.class)
abstract class ChestModelListMixin {
    @Shadow public ModelPart lid;
    @Shadow public ModelPart base;
    @Shadow public ModelPart lock;
    @Shadow public abstract void renderParts();

    @Unique private static final boolean gore$trial = Boolean.getBoolean("gore.trial.chestList");
    @Unique private static final int gore$mode = 16;
    @Unique private int gore$list;
    @Unique private boolean gore$compiling;
    @Unique private final PartSnapshot[] gore$parts = new PartSnapshot[3];

    @Inject(method = "renderParts", at = @At("HEAD"), cancellable = true)
    private void gore$replayClosedChest(CallbackInfo callback) {
        if (gg.gore.client.performance.NativeParts.ON) return; // the parts are on the card already, see NativePartMixin
        if ((!gg.gore.client.performance.RenderOptions.Feature.CHEST_LISTS.enabled()
            && (!gore$trial || (PipelineTrial.mode & gore$mode) == 0)) || gore$compiling || lid.rotationX != 0) return;
        Object model = this;
        if (model.getClass() != ChestModel.class && model.getClass() != LargeChestModel.class) return;
        if (!gore$eligible(lid) || !gore$eligible(base) || !gore$eligible(lock)) return;
        lock.rotationX = lid.rotationX; // Vanilla synchronizes the latch with the lid before drawing.
        if (gore$list != 0 && gore$parts[0].matches(lid) &&
            gore$parts[1].matches(lock) && gore$parts[2].matches(base)) {
            GL11.glCallList(gore$list);
            callback.cancel();
            return;
        }
        // Do not compile a list inside another list or while a model part is compiling its own list.
        if (GL11.glGetInteger(GL11.GL_LIST_INDEX) != 0) return;
        if (gore$list == 0) gore$list = GL11.glGenLists(1);
        if (gore$list == 0) return;
        gore$parts[0] = new PartSnapshot(lid);
        gore$parts[1] = new PartSnapshot(lock);
        gore$parts[2] = new PartSnapshot(base);
        gore$compiling = true;
        GL11.glNewList(gore$list, GL11.GL_COMPILE_AND_EXECUTE);
        try {
            renderParts();
        } finally {
            GL11.glEndList();
            gore$compiling = false;
        }
        callback.cancel();
    }

    @Unique
    private static boolean gore$eligible(ModelPart part) {
        return part.getClass() == ModelPart.class && part.visible && !part.invisible &&
            (part.children == null || part.children.isEmpty()) && ((ModelPartListAccess) part).gore$isCompiled();
    }

    private static final class PartSnapshot {
        private final ModelPart part;
        private final int list;
        private final float x, y, z, rx, ry, rz, tx, ty, tz;

        PartSnapshot(ModelPart part) {
            this.part = part;
            this.list = ((ModelPartListAccess) part).gore$list();
            this.x = part.x; this.y = part.y; this.z = part.z;
            this.rx = part.rotationX; this.ry = part.rotationY; this.rz = part.rotationZ;
            this.tx = part.translateX; this.ty = part.translateY; this.tz = part.translateZ;
        }

        boolean matches(ModelPart candidate) {
            return part == candidate && list == ((ModelPartListAccess) candidate).gore$list() &&
                x == candidate.x && y == candidate.y && z == candidate.z &&
                rx == candidate.rotationX && ry == candidate.rotationY && rz == candidate.rotationZ &&
                tx == candidate.translateX && ty == candidate.translateY && tz == candidate.translateZ;
        }
    }
}
