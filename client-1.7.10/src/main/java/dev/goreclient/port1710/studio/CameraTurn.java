package dev.goreclient.port1710.studio;

/** How fast the camera turns, evened out: a mouse reports less often than the game draws. */
final class CameraTurn {
    private static final float MOST = 14;
    private float yaw, pitch, right, down;
    private long before;

    void forget() { before = 0; right = down = 0; }

    /** Degrees turned to the right and down while the shutter is open. False: too little to see. */
    boolean see(float nowYaw, float nowPitch, long now, float shutter, float[] out) {
        double dt = (now - before) / 1e6;
        float x = ((nowYaw - yaw) % 360 + 540) % 360 - 180, y = nowPitch - pitch;
        boolean known = before != 0 && dt > 0 && dt < 120 && Math.abs(x) < 65 && Math.abs(y) < 60;
        yaw = nowYaw; pitch = nowPitch; before = now;
        if (!known) { right = down = 0; return false; }
        float follow = (float) (1 - Math.exp(-dt / 10));
        right += ((float) (x / dt) - right) * follow;
        down += ((float) (y / dt) - down) * follow;
        float a = right * shutter, b = down * shutter, size = (float) Math.sqrt(a * a + b * b);
        if (size < .05F) return false;
        float fit = Math.min(1, MOST / size);
        out[0] = a * fit; out[1] = b * fit;
        return true;
    }
}
