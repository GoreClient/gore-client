package dev.goreclient.port1710.studio;

/** Fixed Gore tokens for the Studio UI. Gameplay/HUD colors are independent. */
public enum StudioTheme {
    GORE;

    public final int surface, header, scrim, raised, hover, line, inactive;
    public final int accent, active, selected, controlEdge, focus, ink, muted;
    public final int card, cardHover, band, bandActive, row, rowHover, inset, track, trackHover;
    public final int spatterRgb = 0xbf0406;

    StudioTheme() {
        int base = 0xff080607;
        accent = 0xffef3030;
        active = 0xffb21818;
        surface = withAlpha(base, 175);
        header = withAlpha(blend(base, 0xff0d0d10, .22f), 238);
        scrim = blend(base, 0xff000000, .40f);
        ink = 0xfff2f4f6;
        muted = 0xffd9d3d5;
        raised = 0xff211b1d;
        hover = 0xff3b292c;
        line = 0xff302828;
        inactive = 0xff433b3d;
        selected = 0xff641313;
        controlEdge = 0xff786669;
        focus = 0xffffc5c5;
        card = withAlpha(blend(base, accent, .055f), 152);
        cardHover = withAlpha(blend(base, accent, .115f), 172);
        band = withAlpha(blend(base, accent, .085f), 184);
        bandActive = withAlpha(blend(base, active, .54f), 206);
        row = withAlpha(blend(base, accent, .06f), 153);
        rowHover = withAlpha(blend(base, accent, .12f), 170);
        inset = withAlpha(base, 220);
        track = 0xff515965;
        trackHover = 0xff788393;
    }

    // The retired theme preference is no longer read or written.
    public static StudioTheme active() { return GORE; }

    public static int withAlpha(int color, int alpha) {
        return (color & 0x00ffffff) | (alpha & 255) << 24;
    }

    public static int blend(int from, int to, float amount) {
        float t = Math.max(0f, Math.min(1f, amount));
        return channel(from, to, 24, t) << 24 | channel(from, to, 16, t) << 16
            | channel(from, to, 8, t) << 8 | channel(from, to, 0, t);
    }

    private static int channel(int from, int to, int shift, float t) {
        int start = (from >>> shift) & 255, end = (to >>> shift) & 255;
        return start + Math.round((end - start) * t);
    }
}
