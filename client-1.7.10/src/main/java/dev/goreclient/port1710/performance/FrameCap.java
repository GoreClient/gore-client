package dev.goreclient.port1710.performance;

/**
 * The Max Framerate values: 10 to 250 as in vanilla, then up to 1000, then Unlimited. The number in options.txt is the
 * cap itself. 260 stays Unlimited, as vanilla and OptiFine write it; they run any larger number without a limit.
 */
public final class FrameCap {
    public static final int UNLIMITED = 260;
    public static final int MAX = 1000;
    private static final int MIN = 10;
    /** Slider positions from left to right. */
    private static final int[] STOPS = stops();

    private FrameCap() {}

    private static int[] stops() {
        int[] stops = new int[48];
        int count = 0;
        for (int fps = MIN; fps <= 250; fps += 10) stops[count++] = fps;
        for (int fps = 280; fps <= 500; fps += 20) stops[count++] = fps;
        for (int fps = 550; fps <= MAX; fps += 50) stops[count++] = fps;
        stops[count] = UNLIMITED;
        return stops;
    }

    /** A cap that vanilla's own check would take for Unlimited. */
    public static boolean high(int fps) {
        return fps > UNLIMITED && fps <= MAX;
    }

    /** Checks a number read from options.txt. Zero and less, or more than the slider offers, mean no limit. */
    public static int fromFile(int fps) {
        return fps <= 0 || fps > MAX ? UNLIMITED : Math.max(MIN, fps);
    }

    /** Where a cap sits on the slider, 0 to 1. A number between two stops shows at the nearer one. */
    public static float toSlider(float value) {
        int fps = (int) value, last = STOPS.length - 1, best = 0;
        if (fps == UNLIMITED) return 1;
        for (int i = 1; i < last; i++)
            if (Math.abs(STOPS[i] - fps) < Math.abs(STOPS[best] - fps)) best = i;
        return (float) best / last;
    }

    public static float fromSlider(float position) {
        int last = STOPS.length - 1;
        return STOPS[Math.max(0, Math.min(last, Math.round(position * last)))];
    }
}
