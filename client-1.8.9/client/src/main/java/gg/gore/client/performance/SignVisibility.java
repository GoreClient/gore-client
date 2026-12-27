package gg.gore.client.performance;

import java.lang.ref.WeakReference;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.ChestBlockEntity;
import net.minecraft.client.render.block.entity.ChestRenderer;
import net.minecraft.block.entity.SignBlockEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.render.block.entity.BlockEntityRenderDispatcher;
import net.minecraft.client.render.block.entity.SignRenderer;
import org.lwjgl.opengl.GL15;

/** Sample real sign draws against the opaque depth buffer. Never wait on a GPU result. */
public final class SignVisibility {
    private static final boolean ENABLED = !"false".equals(System.getProperty("gore.performance.signOcclusion"));
    // Fixed capacity, no per-world GPU objects. A collision simply draws the new sign.
    private static final SignVisibility[] slots = new SignVisibility[256];
    private final int query = GL15.glGenQueries();
    private WeakReference<BlockEntity> owner;
    private boolean pending, hidden;
    private long sampled;
    private double x, y, z;
    private float yaw, pitch;

    private SignVisibility() {}

    private static boolean eligible(BlockEntityRenderDispatcher d, BlockEntity b) {
        if (!ENABLED || !RenderOptions.Feature.SIGN_OCCLUSION.enabled() || b == null || !BlockEntityVisibility.inWorldPass()) return false;
        boolean chest=b.getClass()==ChestBlockEntity.class;
        if (chest) {
            if ((PipelineTrial.mode&4)==0) return false;
            ChestBlockEntity c=(ChestBlockEntity)b;
            if (!closed(c)||!closed(c.northNeighbor)||!closed(c.southNeighbor)||!closed(c.eastNeighbor)||!closed(c.westNeighbor))return false;
        } else if (b.getClass()!=SignBlockEntity.class || ((SignBlockEntity)b).currentRow>=0)return false;
        Object renderer = d.getRenderer(b);
        if (renderer == null || renderer.getClass() != (chest?ChestRenderer.class:SignRenderer.class)) return false;
        Minecraft mc = Minecraft.getInstance();
        return mc.options.perspective == 0 && !mc.options.anaglyph && mc.screen == null
            && b.squaredDistanceTo(d.cameraX, d.cameraY, d.cameraZ) > 9;
    }

    private static boolean closed(ChestBlockEntity c){
        return c==null || c.animationProgress==0 && c.lastAnimationProgress==0 && c.viewerCount==0;
    }
    private static SignVisibility slot(BlockEntity b) {
        int i = System.identityHashCode(b) & (slots.length - 1);
        if (slots[i] == null) slots[i] = new SignVisibility();
        return slots[i];
    }

    private boolean sameView(BlockEntityRenderDispatcher d, BlockEntity b) {
        return owner != null && owner.get() == b && x == d.cameraX && y == d.cameraY && z == d.cameraZ
            && yaw == d.cameraYaw && pitch == d.cameraPitch;
    }

    public static boolean hidden(BlockEntityRenderDispatcher d, BlockEntity b) {
        if (!eligible(d, b)) return false;
        SignVisibility s = slot(b);
        if (s.pending && GL15.glGetQueryObjecti(s.query, GL15.GL_QUERY_RESULT_AVAILABLE) != 0) {
            s.hidden = GL15.glGetQueryObjecti(s.query, GL15.GL_QUERY_RESULT) == 0;
            s.pending = false;
        }
        // A new view immediately draws again. Recheck stationary views too, so that
        // a removed occluder can hide a sign for at most 20 ms.
        boolean h=s.hidden && s.sameView(d, b) && System.nanoTime() - s.sampled < 20_000_000L;
        if(b instanceof ChestBlockEntity){TerrainAudit.chests++;if(h)TerrainAudit.hidden++;}
        return h;
    }

    public static boolean begin(BlockEntityRenderDispatcher d, BlockEntity b) {
        if (!eligible(d, b)) return false;
        SignVisibility s = slot(b);
        if (s.pending || s.query == 0) return false;
        long now = System.nanoTime();
        if (now - s.sampled < (s.hidden ? 20_000_000L : 80_000_000L)) return false;
        if (GL15.glGetQueryi(GL15.GL_SAMPLES_PASSED, GL15.GL_CURRENT_QUERY) != 0) return false;
        if (s.owner == null || s.owner.get() != b) s.owner = new WeakReference<>(b);
        s.x = d.cameraX;
        s.y = d.cameraY;
        s.z = d.cameraZ;
        s.yaw = d.cameraYaw;
        s.pitch = d.cameraPitch;
        s.sampled = now;
        s.pending = true;
        s.hidden = false;
        GL15.glBeginQuery(GL15.GL_SAMPLES_PASSED, s.query);
        return true;
    }

    public static void end() {
        GL15.glEndQuery(GL15.GL_SAMPLES_PASSED);
    }
}
