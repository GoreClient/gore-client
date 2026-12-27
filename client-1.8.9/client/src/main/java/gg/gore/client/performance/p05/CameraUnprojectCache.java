package gg.gore.client.performance.p05;

import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import org.lwjgl.util.glu.GLU;

/** Memoizes only successful unprojections with bit-identical inputs. GL state
 * is still queried by vanilla each frame; no matrix ownership is assumed.
 */
public final class CameraUnprojectCache {
    private final int[] previous = new int[39];
    private final int[] key = new int[39];
    private final float[] result = new float[3];
    private boolean valid;

    public boolean unproject(float x, float y, float z, FloatBuffer model, FloatBuffer projection,
            IntBuffer viewport, FloatBuffer output) {
        if (model.remaining() < 16 || projection.remaining() < 16 || viewport.remaining() < 4
                || output.remaining() < 3 || output.isReadOnly() || model == output || projection == output) {
            valid = false;
            return GLU.gluUnProject(x, y, z, model, projection, viewport, output);
        }
        key[0] = Float.floatToRawIntBits(x);
        key[1] = Float.floatToRawIntBits(y);
        key[2] = Float.floatToRawIntBits(z);
        for (int i = 0; i < 16; i++) {
            key[i+3] = Float.floatToRawIntBits(model.get(model.position()+i));
            key[i+19] = Float.floatToRawIntBits(projection.get(projection.position()+i));
        }
        for (int i = 0; i < 4; i++) key[i+35] = viewport.get(viewport.position()+i);
        if (valid && java.util.Arrays.equals(key, previous)) {
            for (int i = 0; i < 3; i++) output.put(output.position()+i, result[i]);
            return true;
        }
        valid = false;
        boolean success = GLU.gluUnProject(x, y, z, model, projection, viewport, output);
        if (success) {
            for (int i = 0; i < 3; i++) result[i] = output.get(output.position()+i);
            System.arraycopy(key, 0, previous, 0, key.length);
            valid = true;
        }
        return success;
    }
}
