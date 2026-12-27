package dev.goreclient.port1710.gui;

/** Physical viewport determines menu density. HUD positions remain Minecraft coordinates. */
final class StudioLayout {
    final int width, height, columns, gap, cardHeight;
    final float scale;

    StudioLayout(int pixelsX, int pixelsY) {
        width = pixelsX >= 700 ? 592 : pixelsX >= 510 ? 480 : 388;
        height = pixelsY >= 440 ? 368 : pixelsY >= 330 ? 320 : 266;
        columns = width >= 560 ? 4 : width >= 450 ? 3 : 2;
        gap = height >= 320 ? 8 : 6;
        cardHeight = height >= 350 ? 87 : height >= 300 ? 78 : 73;
        float fit = Math.min(pixelsX * .94f / width, pixelsY * .93f / height);
        float desired = Math.min(pixelsX * .64f / width, pixelsY * .72f / height);
        // At common desktop sizes align Minecraft glyphs to whole framebuffer pixels.
        float ideal = Math.max(1f, desired);
        float nearest = Math.round(ideal);
        scale = Math.min(fit, Math.abs(ideal-nearest) <= .23f ? nearest : ideal);
    }

    int cardLeft(int column) {
        return 12 + column * (width - 24 + gap) / columns;
    }

    int cardWidth(int column) {
        return cardLeft(column + 1) - cardLeft(column) - gap;
    }

    static float ease(long elapsed, long duration) {
        float t = 1f - Math.max(0f, Math.min(1f, elapsed / (float)duration));
        return 1f - t * t * t;
    }
}
