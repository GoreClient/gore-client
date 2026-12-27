package dev.goreclient.port1710.performance;

import java.util.concurrent.locks.LockSupport;

/**
 * Turns the vertices of the armour pieces on a second thread while the game thread goes on with the next player. Jobs run
 * one at a time and in order, on whichever thread holds the turn: the helper, or the game thread when it needs the result
 * and the helper is behind, busy or gone. So the result never depends on the helper being there. It is only woken for a
 * crowd, a few players are done by the game thread itself.
 */
final class ArmorWriter {
    private static final boolean HELPER = !Boolean.getBoolean("gore.performance.armorHelper.forceOff") && Runtime.getRuntime().availableProcessors() >= 6;
    /** Jobs waiting before the helper is woken: waking a thread costs about as much as a few jobs. */
    private static final int CROWD = 24;

    private static final class Job {
        BakedPart part;
        int[] data, glow;
        int from, to, color, light;
        float rx, ry, rz, x, y, z, scale;
        double size, atX, atY, atZ, a00, a01, a02, a10, a11, a12, a20, a21, a22;

        void run(int[] moved) {
            if (part != null) write(moved);
            else glow();
        }

        private void write(int[] moved) {
            double sx = Math.sin(rx), cx = Math.cos(rx), sy = Math.sin(ry), cy = Math.cos(ry), sz = Math.sin(rz), cz = Math.cos(rz);
            double m00 = cz * cy, m01 = cz * sy * sx - sz * cx, m02 = cz * sy * cx + sz * sx,
                    m10 = sz * cy, m11 = sz * sy * sx + cz * cx, m12 = sz * sy * cx - cz * sx, m20 = -sy, m21 = cy * sx, m22 = cy * cx;
            double tx = x * size, ty = y * size, tz = z * size;
            part.write(moved, data, from, 0, 0, 0, (float) (scale * size),
                    atX + a00 * tx + a01 * ty + a02 * tz, atY + a10 * tx + a11 * ty + a12 * tz, atZ + a20 * tx + a21 * ty + a22 * tz,
                    a00 * m00 + a01 * m10 + a02 * m20, a00 * m01 + a01 * m11 + a02 * m21, a00 * m02 + a01 * m12 + a02 * m22,
                    a10 * m00 + a11 * m10 + a12 * m20, a10 * m01 + a11 * m11 + a12 * m21, a10 * m02 + a11 * m12 + a12 * m22,
                    a20 * m00 + a21 * m10 + a22 * m20, a20 * m01 + a21 * m11 + a22 * m21, a20 * m02 + a21 * m12 + a22 * m22, color, light);
        }

        /** What vanilla does with the texture matrix, twice: a third of the size, turned, sliding with time. */
        private void glow() {
            int[] in = data, out = glow;
            for (int pass = 0; pass < 2; pass++) {
                double angle = Math.toRadians(30.0 - pass * 60.0), sin = Math.sin(angle), cos = Math.cos(angle);
                double slide = x * (0.001 + pass * 0.003) * 20.0;
                for (int i = from, o = from / 2 + pass * 2; i < to; i += 8, o += 4) {
                    double u = Float.intBitsToFloat(in[i + 3]), v = Float.intBitsToFloat(in[i + 4]) + slide;
                    out[o] = Float.floatToRawIntBits((float) ((cos * u - sin * v) * 0.33333334f));
                    out[o + 1] = Float.floatToRawIntBits((float) ((sin * u + cos * v) * 0.33333334f));
                }
            }
        }
    }

    private static Job[] jobs = jobs(new Job[256], 0);
    /** Jobs given out; only the game thread changes it, and only after the job is complete. */
    private static volatile int given;
    /** Jobs finished; only changed by who has the turn. */
    private static volatile int done;
    private static final java.util.concurrent.atomic.AtomicBoolean TURN = new java.util.concurrent.atomic.AtomicBoolean();
    private static volatile boolean asleep;
    private static volatile Throwable failure;
    private static Thread helper;
    private static int waiting;
    private static int[] own = new int[192];

    private ArmorWriter() {}

    private static Job[] jobs(Job[] to, int from) {
        for (int i = from; i < to.length; i++) to[i] = new Job();
        return to;
    }

    private static Job next() {
        int n = given;
        if (n == jobs.length) {
            // Nobody may be looking at the list while it is replaced.
            finish();
            if (n >= 1 << 14) {
                begin();
                n = 0;
            } else jobs = jobs(java.util.Arrays.copyOf(jobs, n * 2), n);
        }
        return jobs[n];
    }

    private static void give() {
        int n = given + 1;
        given = n;
        if (HELPER && ++waiting >= CROWD && failure == null) {
            waiting = 0;
            if (helper == null) start();
            else if (asleep) LockSupport.unpark(helper);
        }
    }

    /** Before the first job of a frame. */
    static void begin() {
        finish();
        waiting = 0;
        // With the turn, so that the helper never sees one number of this frame and one of the last.
        while (!TURN.compareAndSet(false, true)) Thread.yield();
        given = 0;
        done = 0;
        TURN.set(false);
    }

    static void part(BakedPart part, int[] data, int from, int color, int light, float rx, float ry, float rz, float x, float y, float z, float scale,
            double size, double atX, double atY, double atZ, double a00, double a01, double a02, double a10, double a11, double a12, double a20, double a21, double a22) {
        Job j = next();
        j.part = part; j.data = data; j.glow = null; j.from = from; j.color = color; j.light = light;
        j.rx = rx; j.ry = ry; j.rz = rz; j.x = x; j.y = y; j.z = z; j.scale = scale;
        j.size = size; j.atX = atX; j.atY = atY; j.atZ = atZ;
        j.a00 = a00; j.a01 = a01; j.a02 = a02; j.a10 = a10; j.a11 = a11; j.a12 = a12; j.a20 = a20; j.a21 = a21; j.a22 = a22;
        give();
    }

    static void glow(int[] data, int[] glow, int from, int to, float time) {
        Job j = next();
        j.part = null; j.data = data; j.glow = glow; j.from = from; j.to = to; j.x = time;
        give();
    }

    /** Until every job given so far is done, with the game thread's help. */
    static void finish() {
        int all = given;
        for (int spins = 0; done < all; ) {
            if (TURN.compareAndSet(false, true)) {
                try {
                    int n = done;
                    if (n < all) own = one(n, own);
                } finally { TURN.set(false); }
                spins = 0;
            } else if (++spins > 2000) Thread.yield();
        }
        if (failure != null) report();
    }

    /** Runs job n; the caller has the turn. Counts it as done whatever happens, so that nobody waits for ever. */
    private static int[] one(int n, int[] moved) {
        try {
            Job j = jobs[n];
            if (j.part != null && moved.length < j.part.numbers()) moved = new int[j.part.numbers()];
            j.run(moved);
        } catch (Throwable t) {
            if (failure == null) failure = t;
        } finally { done = n + 1; }
        return moved;
    }

    private static boolean reported;

    private static void report() {
        if (reported) return;
        reported = true;
        System.err.println("[Gore] armour helper switched off after an error: " + failure);
        failure.printStackTrace();
    }

    private static void start() {
        Thread t = new Thread(ArmorWriter::help, "Gore armour helper");
        t.setDaemon(true);
        t.setPriority(Thread.NORM_PRIORITY + 2); // like the game thread, which waits for it
        helper = t;
        try { t.start(); }
        catch (Throwable e) { failure = e; } // no thread to be had: the game thread does it all
    }

    private static void help() {
        int[] moved = new int[192];
        while (true) {
            boolean worked = false;
            if (done < given && TURN.compareAndSet(false, true)) {
                try {
                    int n = done;
                    if (n < given) { moved = one(n, moved); worked = true; }
                } finally { TURN.set(false); }
            }
            if (worked) continue;
            asleep = true;
            if (done >= given) LockSupport.park(ArmorWriter.class);
            else Thread.yield();
            asleep = false;
        }
    }
}
