package dev.goreclient.port1710.performance;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.concurrent.locks.LockSupport;

/**
 * Holds frame caps where a frame is as short as one Windows sleep: at most one sleep, ended early by as much as sleeps
 * have been late, then a spin to the exact time. Render thread only.
 */
public final class FramePacer {
    /** Time and waiting; tests bring their own. */
    interface Host {
        long nanos();
        void sleep(long nanos);
        void spin();
    }

    public static final FramePacer GAME = new FramePacer(new SystemHost());

    private static final long EXPECTED_LATE = 1_000_000L;
    private static final long MOST_LATE = 4_000_000L;
    private static final long SLACK = 150_000L;
    private static final long PAUSE = 100_000_000L;

    private final Host host;
    private int cap;
    private long due;
    private long late;

    FramePacer(Host host) {
        this.host = host;
    }

    /** At the end of a frame: returns when the next one may start. */
    public void await(int fps) {
        long now = host.nanos(), period = 1_000_000_000L / fps;
        if (fps != cap || now - due > PAUSE) { // another cap, or back from a menu or a long stall
            cap = fps;
            late = EXPECTED_LATE;
            due = now + period;
            return;
        }
        long sleep = due - now - late - SLACK;
        if (sleep > 0) {
            host.sleep(sleep);
            long woke = host.nanos();
            learn(woke - now - sleep);
            now = woke;
        }
        while (due - now > 0) {
            host.spin();
            now = host.nanos();
        }
        // A slightly late frame keeps the schedule, so the average holds. A longer one is not made up for.
        due += period;
        if (due - now <= 0) due = now + period;
    }

    // Up fast, down slowly: a late wake costs a frame, an early one a little spinning.
    private void learn(long over) {
        if (over <= 0) return;
        over = Math.min(over, MOST_LATE);
        if (over > late) late += (over - late) / 2;
        else late -= (late - over) / 64;
    }

    private static final class SystemHost implements Host {
        // The client is built for Java 8, which has no Thread.onSpinWait.
        private static final MethodHandle SPIN_WAIT = spinWait();

        private static MethodHandle spinWait() {
            try {
                return MethodHandles.publicLookup().findStatic(Thread.class, "onSpinWait", MethodType.methodType(void.class));
            } catch (ReflectiveOperationException java8) {
                return null;
            }
        }

        @Override public long nanos() { return System.nanoTime(); }

        @Override public void sleep(long nanos) { LockSupport.parkNanos(nanos); }

        @Override public void spin() {
            if (SPIN_WAIT == null) {
                Thread.yield();
                return;
            }
            try { SPIN_WAIT.invokeExact(); } catch (Throwable failure) { throw new IllegalStateException(failure); }
        }
    }
}
