package dev.goreclient.port1710.hud.media;

import dev.goreclient.port1710.hud.HudOptions;
import dev.goreclient.port1710.hud.HudProfiles.Widget;
import dev.goreclient.port1710.studio.StudioColors;
import dev.goreclient.port1710.studio.StudioConfig;
import java.nio.ByteBuffer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.render.TextRenderer;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import static dev.goreclient.port1710.hud.HudOptions.Control.*;

/**
 * The media player card. Layout, sizes, timing and drawing are ported to Java from Polyfrost
 * EvergreenHUD, GPL-3.0 (see META-INF/licenses/EvergreenHUD-GPL-3.0.txt), and changed for Gore's HUD in 2026.
 */
public final class MediaCard {
    private static final float INSET = 6, ART = 38, ART_GAP = 8, MIN_TEXT = 72, MAX_TEXT = 160;
    private static final float BAR = 6, BAR_GAP = 7, BUTTON = 9, SPACING = 24, HIT = 11.5f, KNOB = 2.2f, TIME_GAP = 4;
    private static final float TITLE = 8 / 9f, ARTIST = 7 / 9f, TIME = 6 / 9f, SCROLL_GAP = 24, SCROLL_SPEED = .02f;
    private static final long SCROLL_PAUSE = 2000;
    private static final int ABOVE = 1, HIDDEN = 2, SQUARE = 1, WAVE = 2;
    private static final MediaInfo EXAMPLE = MediaInfo.example();

    private MediaCard() {}

    private static HudOptions options() { return StudioConfig.layout(Widget.MEDIA).options; }

    // ---- what is shown ----
    private static MediaInfo shown() {
        MediaWatcher.use(options().on(MEDIA_PREFER));
        MediaInfo live = MediaWatcher.current();
        return live == null ? EXAMPLE : live;
    }

    private static String rawTitle, rawArtist, title = "", artist = "", cutTitle = "", cutArtist = "";
    private static boolean cleaned;
    private static long measured, scrollStart;
    private static float titleWidth, textWidth;
    private static char digit = '0';

    private static void measure(TextRenderer font, MediaInfo info, boolean clean) {
        long now = System.currentTimeMillis();
        boolean same = info.title.equals(rawTitle) && info.artist.equals(rawArtist) && clean == cleaned;
        // Once a second again: a resource pack or language can change the letters.
        if (same && now - measured < 1000 && now >= measured) return;
        measured = now;
        if (!same) {
            String next = plain(clean ? MediaWatcher.clean(info.title) : info.title);
            if (!next.equals(title)) scrollStart = now;
            title = next;
            artist = plain(info.artist);
            rawTitle = info.title; rawArtist = info.artist; cleaned = clean;
        }
        titleWidth = font.getWidth(title) * TITLE;
        float artistWidth = font.getWidth(artist) * ARTIST;
        textWidth = Math.max(MIN_TEXT, Math.min(MAX_TEXT, Math.max(titleWidth, artistWidth)));
        cutTitle = cut(font, title, textWidth / TITLE);
        cutArtist = cut(font, artist, textWidth / ARTIST);
        int most = -1;
        for (char c = '0'; c <= '9'; c++) if (font.getWidth(c) > most) { most = font.getWidth(c); digit = c; }
    }
    /** A title is text from another program: no colour codes and no control characters. */
    private static String plain(String text) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c != '\u00a7' && !Character.isISOControl(c)) out.append(c);
        }
        return out.toString();
    }
    private static String cut(TextRenderer font, String text, float width) {
        if (font.getWidth(text) <= width) return text;
        int end = text.length();
        while (end > 1 && font.getWidth(text.substring(0, end).trim() + "\u2026") > width) end--;
        return text.substring(0, end).trim() + "\u2026";
    }

    public static int width(TextRenderer font) {
        HudOptions o = options();
        measure(font, shown(), o.on(MEDIA_CLEAN));
        return (int) Math.ceil(textX(o) + textWidth + 2 * INSET);
    }
    public static int height() {
        return (int) (ART + (options().get(MEDIA_SEEK) == HIDDEN ? 0 : BAR_GAP + BAR) + 2 * INSET);
    }
    private static float textX(HudOptions o) { return o.on(MEDIA_ART) ? ART + ART_GAP : 0; }
    private static float contentTop(HudOptions o) { return o.get(MEDIA_SEEK) == ABOVE ? BAR + BAR_GAP : 0; }
    private static float barTop(HudOptions o) { return o.get(MEDIA_SEEK) == ABOVE ? 0 : ART + BAR_GAP; }
    private static float buttonX(HudOptions o, int button) { return textX(o) + textWidth / 2 + (button - 1) * SPACING; }
    private static float buttonY(HudOptions o) { return contentTop(o) + ART - BUTTON; }

    private static long popStart;
    /** False when there is nothing to show in the game. The HUD editor always draws the card. */
    public static boolean visible(Minecraft game) {
        HudOptions o = options();
        shown();
        boolean chat = MediaGl.chat(game), wanted = !o.on(MEDIA_CHAT_ONLY) || chat;
        if (!wanted) popStart = System.currentTimeMillis();
        return wanted && MediaWatcher.current() != null;
    }

    // ---- place on screen, for the mouse and for cutting a long title ----
    private static boolean placing;
    private static float originX, originY, originScale;
    private static long drawnAt;
    public static void place(float x, float y, float scale) {
        placing = true; originX = x; originY = y; originScale = scale; drawnAt = System.nanoTime();
    }

    private static int buttonAt(HudOptions o, float x, float y) {
        for (int i = 0; i < 3; i++) if (Math.abs(x - buttonX(o, i)) <= HIT && Math.abs(y - buttonY(o)) <= HIT) return i;
        return -1;
    }
    private static boolean usable(MediaInfo info, int button) {
        return button == 0 ? info.canPrevious : button == 1 ? info.canToggle : info.canNext;
    }
    /** A click in the open chat. True when the card has used it. */
    public static boolean click(TextRenderer font, int mouseX, int mouseY, int button) {
        MediaInfo info = MediaWatcher.current();
        if (info == null || button > 1 || drawnAt == 0 || System.nanoTime() - drawnAt > 200_000_000L) return false;
        HudOptions o = options();
        float x = (mouseX + .5f - originX) / originScale - INSET, y = (mouseY + .5f - originY) / originScale - INSET;
        int hit = buttonAt(o, x, y);
        if (hit >= 0) {
            if (!usable(info, hit)) return false;
            if (hit == 0) MediaWatcher.previous(); else if (hit == 1) MediaWatcher.toggle(); else MediaWatcher.next();
            return true;
        }
        float width = textX(o) + textWidth, top = barTop(o);
        if (!info.canSeek || o.get(MEDIA_SEEK) == HIDDEN || x < 0 || x > width || y < top - 3 || y > top + BAR + 3) return false;
        float span = width * o.get(MEDIA_SEEK_WIDTH) / 100f, slot = o.on(MEDIA_TIMES) ? slot(font, info, position(info)) + TIME_GAP : 0;
        float left = (width - span) / 2 + slot, bar = span - 2 * slot;
        if (bar <= 0 || x < left - KNOB || x > left + bar + KNOB) return false;
        long target = (long) ((double) Math.max(0, Math.min(1, (x - left) / bar)) * info.length);
        seekTo(target);
        MediaWatcher.seek(target);
        return true;
    }

    // ---- a position that moves evenly between two readings ----
    private static double at;
    private static long atTime, sought;
    private static MediaInfo atInfo = EXAMPLE;
    private static void seekTo(long position) { at = position; atTime = sought = System.currentTimeMillis(); }
    private static long position(MediaInfo info) {
        if (info == EXAMPLE) return info.position;
        if (info.estimated && info.length == 0) return 0;
        long now = System.currentTimeMillis();
        double target = info.positionAt(now);
        boolean same = info.session.equals(atInfo.session) && info.title.equals(atInfo.title) && info.artist.equals(atInfo.artist);
        boolean snap = !same || now - atTime > 1000 || now < atTime, moving = info.playing && info.rate > 0;
        double elapsed = Math.max(0, Math.min(1000, now - atTime)), guess = moving ? at + elapsed * info.rate : at, error = target - guess;
        boolean near = error > -1000 * Math.max(.1, Math.min(1, info.rate)) && error < 1500;
        if (snap || now - sought > 1500 || near && info.sampledAt > sought) sought = 0;
        if (snap) at = target;
        else if (sought != 0) at = guess;
        else if (!moving || !near) at = target;
        else at = Math.max(at, guess + error * (1 - Math.exp(-elapsed / (error < 0 ? 150 : 250))));
        if (info.length > 0) at = Math.min(at, info.length);
        atTime = now;
        atInfo = info;
        return (long) at;
    }
    private static long step(long position, long length) {
        if (length > 0 && position >= length) return length;
        long step = length > 0 ? Math.max(1, Math.min(250, length / 2000)) : 1000;
        return position - position % 1000 % step;
    }

    private static String clock(long ms) {
        long total = Math.max(0, ms / 1000), hours = total / 3600, minutes = total % 3600 / 60, seconds = total % 60;
        return (hours > 0 ? hours + (minutes < 10 ? ":0" : ":") : "") + minutes + (seconds < 10 ? ":0" : ":") + seconds;
    }
    private static long leftSecond = -1, rightSecond = -1;
    private static String leftClock = "", rightClock = "";
    private static String left(MediaInfo info, long position) {
        if (info.estimated && info.length == 0) return "--:--";
        if (position / 1000 != leftSecond) { leftSecond = position / 1000; leftClock = clock(position); }
        return leftClock;
    }
    private static String right(MediaInfo info) {
        if (info.length <= 0) return "--:--";
        if (info.length / 1000 != rightSecond) { rightSecond = info.length / 1000; rightClock = clock(info.length); }
        return rightClock;
    }
    private static String slotFor = "";
    private static float slotWidth;
    private static long slotTime;
    /** Room for the longest time, so the bar does not move as the digits change. */
    private static float slot(TextRenderer font, MediaInfo info, long position) {
        String right = right(info), longest = position > info.length ? left(info, position) : right;
        String key = longest.length() + right;
        if (key.equals(slotFor) && slotTime == measured) return slotWidth;
        StringBuilder wide = new StringBuilder(longest);
        for (int i = 0; i < wide.length(); i++) if (Character.isDigit(wide.charAt(i))) wide.setCharAt(i, digit);
        slotFor = key;
        slotTime = measured;
        return slotWidth = Math.max(font.getWidth(wide.toString()), font.getWidth(right)) * TIME;
    }

    // ---- drawing ----
    private static int list;
    private static int[] key = new int[0], listed;

    public static void draw(Minecraft game, TextRenderer font, StudioConfig.Layout style) {
        HudOptions o = style.options;
        boolean placed = placing;
        placing = false;
        MediaInfo info = shown();
        measure(font, info, o.on(MEDIA_CLEAN));
        boolean live = info != EXAMPLE;
        MediaArt art = live ? MediaWatcher.art() : null;
        int gui = game == null ? 2 : MediaGl.scale(game);
        float unit = gui * style.scale / 100f, width = textX(o) + textWidth;
        long now = System.currentTimeMillis(), position = position(info);
        int seek = o.get(MEDIA_SEEK);
        boolean wave = o.get(MEDIA_SEEK_STYLE) == WAVE;
        if (live && info.playing && !wave) position = step(position, info.length);

        // Colours.
        int accentFrom = o.get(MEDIA_ACCENT), textFrom = o.get(MEDIA_TEXT);
        int accent = art != null && accentFrom == 1 ? art.accent : art != null && accentFrom == 2 ? art.average : StudioColors.argb(o.get(MEDIA_ACCENT_INK));
        int ink = style.color == 0 ? -1 : StudioColors.argb(style.color);
        if (art != null && textFrom > 1)
            ink = adjust(textFrom == 2 ? art.accent : art.average, o.get(MEDIA_SATURATION) / 100f, o.get(MEDIA_LIGHTNESS) / 100f);
        int artistInk = ink, timeInk = ink;
        if (textFrom == 1) {
            ink = StudioColors.argb(o.get(MEDIA_TITLE_INK));
            artistInk = StudioColors.argb(o.get(MEDIA_ARTIST_INK));
            timeInk = StudioColors.argb(o.get(MEDIA_TIME_INK));
        }
        boolean custom = o.on(MEDIA_CONTROLS);
        int controls = custom ? StudioColors.argb(o.get(MEDIA_SKIP_INK)) : ink;
        int glyph = custom ? StudioColors.argb(o.get(MEDIA_GLYPH_INK)) : 0xff101014;

        float pop = 1;
        if (placed && o.on(MEDIA_CHAT_ONLY) && o.on(MEDIA_POP) && !StudioConfig.reducedMotion) {
            float rest = 1 - Math.max(0, Math.min(1, (now - popStart) / 220f));
            pop = 1 - rest * rest * rest;
        }
        int hovered = -1;
        if (placed && MediaGl.chat(game)) {
            float mx = Mouse.getX() / (float) gui, my = (game.height - 1 - Mouse.getY()) / (float) gui;
            hovered = buttonAt(o, (mx - originX) / originScale - INSET, (my - originY) / originScale - INSET);
        }

        float span = width * o.get(MEDIA_SEEK_WIDTH) / 100f, barLeft = (width - span) / 2, barRight = barLeft + span;
        float timeLeft = barLeft, timeRight = barRight;
        if (o.on(MEDIA_TIMES) && seek != HIDDEN) {
            float slot = slot(font, info, position) + TIME_GAP;
            barLeft += slot; barRight -= slot;
        }
        float bar = Math.max(0, barRight - barLeft);
        float filled = info.length > 0 ? bar * Math.max(0, Math.min(1, position / (float) info.length)) : 0;
        if (!wave) filled = Math.round(filled * unit * 4) / (unit * 4);

        float cardWidth = (float) Math.ceil(width + 2 * INSET), cardHeight = height();
        boolean backArt = art != null && o.on(MEDIA_BACK) && o.get(MEDIA_BACK_ALPHA) > 0;
        float corner = style.background > 0 || backArt ? o.get(RADIUS) : 0;
        float artCorner = !o.on(MEDIA_CONCENTRIC) ? o.get(MEDIA_ART_CORNER) : style.background > 0 ? Math.max(0, corner - INSET) : 6;
        if (art != null) prepare(art, o, unit, cardWidth, cardHeight, backArt);

        int[] state = {style.revision, info.playing ? 1 : 0, (info.canPrevious ? 1 : 0) | (info.canToggle ? 2 : 0) | (info.canNext ? 4 : 0), hovered,
            Float.floatToIntBits(filled), Float.floatToIntBits(bar), Float.floatToIntBits(unit), Float.floatToIntBits(textWidth), Float.floatToIntBits(pop),
            accent, ink, controls, glyph, art == null ? 0 : 1, info.length > 0 ? 1 : 0, wave && info.playing ? (int) position : 0, System.identityHashCode(o)};

        GL11.glPushMatrix();
        try {
            if (pop < 1) {
                float size = .9f + .1f * pop;
                GL11.glTranslatef(cardWidth / 2, cardHeight / 2, 0);
                GL11.glScalef(size, size, 1);
                GL11.glTranslatef(-cardWidth / 2, -cardHeight / 2, 0);
            }
            half = .5f / unit;
            // Restore every state by hand-back, so the game's own record of it stays true.
            GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_TEXTURE_BIT | GL11.GL_CURRENT_BIT | GL11.GL_LIGHTING_BIT);
            try {
                GL13.glActiveTexture(GL13.GL_TEXTURE0);
                GL11.glDisable(GL11.GL_ALPHA_TEST);
                GL11.glDisable(GL11.GL_LIGHTING);
                GL11.glDisable(GL11.GL_CULL_FACE);
                GL11.glDisable(GL11.GL_DEPTH_TEST);
                GL11.glEnable(GL11.GL_BLEND);
                GL11.glShadeModel(GL11.GL_SMOOTH);
                GL14.glBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
                GL11.glTexEnvi(GL11.GL_TEXTURE_ENV, GL11.GL_TEXTURE_ENV_MODE, GL11.GL_MODULATE);
                if (backArt) picture(backTexture, 0, 0, cardWidth, cardHeight, corner, backU, backV, alpha(-1, o.get(MEDIA_BACK_ALPHA) / 100f * pop));
                GL11.glDisable(GL11.GL_TEXTURE_2D);
                // The shapes only change a few times a second. A state that lasts two frames goes into a list.
                if (java.util.Arrays.equals(state, listed)) GL11.glCallList(list);
                else {
                    boolean keep = java.util.Arrays.equals(state, key);
                    if (keep && list == 0) list = GL11.glGenLists(1);
                    keep &= list != 0;
                    if (keep) GL11.glNewList(list, GL11.GL_COMPILE);
                    GL11.glBegin(GL11.GL_TRIANGLES);
                    if (style.background > 0)
                        rect(0, 0, cardWidth, cardHeight, corner, alpha(StudioColors.argb(o.get(BG_COLOR)), Math.round(style.background * 2.55f + .01f) / 255f * pop));
                    shapes(o, info, art == null, alpha(ink, pop), alpha(accent, pop), alpha(controls, pop), alpha(glyph, pop), hovered,
                        barLeft + INSET, bar, filled, wave, position, artCorner);
                    GL11.glEnd();
                    if (keep) { GL11.glEndList(); listed = state; GL11.glCallList(list); }
                    key = state;
                }
                if (art != null && o.on(MEDIA_ART)) picture(artTexture, INSET, INSET + contentTop(o), ART, ART, artCorner, 0, 0, alpha(-1, pop));
            } finally { GL11.glPopAttrib(); }

            boolean blend = MediaGl.beginText();
            try {
                float x = INSET + textX(o), y = INSET + contentTop(o);
                boolean fits = titleWidth <= textWidth;
                if (fits || !placed || StudioConfig.reducedMotion) text(font, cutTitle, x, y + 7, TITLE, alpha(ink, pop), style.shadow);
                else scrollTitle(game, font, x, y, gui, now, o.get(MEDIA_SCROLL) == 1, alpha(ink, pop), style.shadow);
                if (!artist.isEmpty()) text(font, cutArtist, x, y + 16, ARTIST, alpha(artistInk, .6f * pop), style.shadow);
                if (o.on(MEDIA_TIMES) && seek != HIDDEN) {
                    String right = right(info);
                    float base = INSET + barTop(o) + BAR / 2 + 7 * TIME / 2;
                    int color = alpha(timeInk, .6f * pop);
                    text(font, left(info, position), INSET + timeLeft, base, TIME, color, style.shadow);
                    text(font, right, INSET + timeRight - font.getWidth(right) * TIME, base, TIME, color, style.shadow);
                }
            } finally { MediaGl.endText(blend); }
        } finally { GL11.glPopMatrix(); }
    }

    private static void text(TextRenderer font, String value, float x, float baseline, float size, int color, boolean shadow) {
        if (color >>> 24 < 4) return; // the game's font draws those solid
        GL11.glPushMatrix();
        GL11.glTranslatef(x, baseline - 7 * size, 0);
        GL11.glScalef(size, size, 1);
        if (shadow) font.drawWithShadow(value, 0, 0, color); else font.draw(value, 0, 0, color);
        GL11.glPopMatrix();
    }

    private static void scrollTitle(Minecraft game, TextRenderer font, float x, float y, int gui, long now, boolean bounce, int color, boolean shadow) {
        long time = Math.max(0, now - scrollStart);
        float offset, lap = titleWidth + SCROLL_GAP;
        if (bounce) {
            float over = titleWidth - textWidth;
            long leg = SCROLL_PAUSE + (long) (over / SCROLL_SPEED), t = time % (leg * 2);
            float slid = Math.min(over, Math.max(0, t % leg - SCROLL_PAUSE) * SCROLL_SPEED);
            offset = t < leg ? slid : over - slid;
        } else offset = Math.min(lap, Math.max(0, time % (SCROLL_PAUSE + (long) (lap / SCROLL_SPEED)) - SCROLL_PAUSE) * SCROLL_SPEED);
        float unit = gui * originScale;
        int left = Math.round(originX * gui + x * unit), right = Math.round(originX * gui + (x + textWidth) * unit);
        int top = Math.round(originY * gui + (y - 2) * unit), bottom = Math.round(originY * gui + (y + 9) * unit);
        GL11.glPushAttrib(GL11.GL_SCISSOR_BIT);
        try {
            GL11.glEnable(GL11.GL_SCISSOR_TEST);
            GL11.glScissor(Math.max(0, left), Math.max(0, game.height - bottom), Math.max(0, right - Math.max(0, left)), Math.max(0, bottom - top));
            text(font, title, x - offset, y + 7, TITLE, color, shadow);
            if (!bounce) text(font, title, x - offset + lap, y + 7, TITLE, color, shadow);
        } finally { GL11.glPopAttrib(); }
    }

    private static void shapes(HudOptions o, MediaInfo info, boolean note, int ink, int accent, int controls, int glyph, int hovered,
                               float barLeft, float bar, float filled, boolean wave, long position, float artCorner) {
        float top = INSET + contentTop(o);
        if (note && o.on(MEDIA_ART)) {
            rect(INSET, top, ART, ART, artCorner, fade(ink, .12f));
            float cx = INSET + ART / 2, cy = top + ART / 2;
            int color = fade(ink, .5f);
            float[] oval = new float[40];
            for (int i = 0; i < 20; i++) {
                oval[i * 2] = cx - 3 + 3 * (float) Math.cos(i * Math.PI / 10);
                oval[i * 2 + 1] = cy + 5.3f + 2.3f * (float) Math.sin(i * Math.PI / 10);
            }
            shape(color, 0, oval);
            rect(cx - 1.4f, cy - 8, 1.6f, 12.4f, .8f, color);
            shape(color, 0, cx, cy - 8, cx + 6, cy - 5.5f, cx + 5.4f, cy - 1.6f, cx + .2f, cy - 3.6f);
        }
        boolean material = o.get(MEDIA_BUTTONS) == 1;
        for (int i = 0; i < 3; i++) {
            boolean usable = usable(info, i), hover = hovered == i && usable;
            float cx = INSET + buttonX(o, i), cy = INSET + buttonY(o), on = usable ? 1 : .3f;
            if (i == 1) toggle(cx, cy, info.playing, material, o.on(MEDIA_CUTOUT), fade(hover ? lighten(accent) : accent, on), fade(glyph, on));
            else skip(cx, cy, i == 0 ? -1 : 1, material, hover, controls, accent, on);
        }
        if (o.get(MEDIA_SEEK) == HIDDEN) return;
        float mid = INSET + barTop(o) + BAR / 2;
        boolean known = info.length > 0;
        int track = fade(ink, .2f);
        if (wave) {
            if (filled < bar) shape(track, .8f, barLeft + filled, mid, barLeft + bar, mid);
            if (!known) return;
            if (filled > 0) wave(barLeft, filled, mid, info.playing ? 1.3f : 0, position, accent);
            rect(barLeft + filled - .8f, mid - BAR / 2, 1.6f, BAR, .8f, accent);
            return;
        }
        float round = o.get(MEDIA_SEEK_STYLE) == SQUARE ? 0 : 1.25f;
        rect(barLeft, mid - 1.25f, bar, 2.5f, round, track);
        if (!known) return;
        if (filled > 0) rect(barLeft, mid - 1.25f, filled, 2.5f, round, accent);
        rect(barLeft + filled - KNOB, mid - KNOB, KNOB * 2, KNOB * 2, round == 0 ? 0 : KNOB, accent);
    }

    private static final float M = 14 / 24f, S = 12 / 24f;
    private static float[] triangle(float cx, float cy, boolean material) {
        return material ? new float[]{cx - 4 * M + .5f, cy - 7 * M + .5f, cx + 7 * M - .8f, cy, cx - 4 * M + .5f, cy + 7 * M - .5f}
            : new float[]{cx - 2.6f, cy - 3.6f, cx + 3.8f, cy, cx - 2.6f, cy + 3.6f};
    }
    private static void toggle(float cx, float cy, boolean playing, boolean material, boolean cutout, int fill, int glyph) {
        float body = material && playing ? 5 : BUTTON, pen = material ? .5f : .6f;
        float[] bars = material ? new float[]{-6 * M, -7 * M, 4 * M, 14 * M, 2 * M, M} : new float[]{-3.4f, -4, 2.6f, 8, .8f, 1};
        if (cutout) {
            if (!playing) ring(cx, cy, body, triangle(cx, cy, material), pen, 0, cx, cy, fill);
            else for (int side = -1; side <= 1; side += 2) {
                float x = cx + (side < 0 ? bars[0] : bars[4]), y = cy + bars[1], r = bars[5];
                ring(cx, cy, body, box(x + r, y + r, bars[2] - 2 * r, bars[3] - 2 * r), r, side, x + bars[2] / 2, cy, fill);
            }
            return;
        }
        rect(cx - BUTTON, cy - BUTTON, BUTTON * 2, BUTTON * 2, body, fill);
        if (playing) {
            rect(cx + bars[0], cy + bars[1], bars[2], bars[3], bars[5], glyph);
            rect(cx + bars[4], cy + bars[1], bars[2], bars[3], bars[5], glyph);
        } else shape(glyph, pen, triangle(cx, cy, material));
    }
    private static void skip(float cx, float cy, int dir, boolean material, boolean hover, int controls, int accent, float on) {
        int color = fade(controls, on);
        if (material) {
            rect(cx - 7.5f, cy - 7.5f, 15, 15, 7.5f, fade(accent, (hover ? .34f : .22f) * on));
            rect(cx + dir * 5 * S - S, cy - 6 * S, 2 * S, 12 * S, .4f, color);
            shape(color, .5f, cx - dir * (6 * S - .5f), cy - 6 * S + .5f, cx - dir * (6 * S - .5f), cy + 6 * S - .5f, cx + dir * (2.5f * S - .8f), cy);
            return;
        }
        if (hover) rect(cx - BUTTON, cy - BUTTON, BUTTON * 2, BUTTON * 2, BUTTON, fade(controls, .16f));
        rect(cx + dir * 4.6f - .8f, cy - 3.8f, 1.6f, 7.6f, .8f, color);
        shape(color, .6f, cx - dir * 4.2f, cy - 3.6f, cx - dir * 4.2f, cy + 3.6f, cx + dir * 2.6f, cy);
    }
    private static void wave(float left, float filled, float mid, float height, long position, int color) {
        int n = (int) Math.ceil(filled / .5f) + 1;
        double phase = position / 1600.0 * 2 * Math.PI;
        float px = 0, py = 0, pnx = 0, pny = 0;
        for (int i = 0; i < n; i++) {
            float dx = Math.min(filled, i * .5f);
            double a = dx / 8 * 2 * Math.PI - phase, slope = height * Math.cos(a) * 2 * Math.PI / 8, size = Math.sqrt(1 + slope * slope);
            float x = left + dx, y = mid + height * (float) Math.sin(a), nx = (float) (-slope / size), ny = (float) (1 / size);
            if (i > 0) {
                float in = .8f - half, out = .8f + half;
                quad(px - pnx * in, py - pny * in, x - nx * in, y - ny * in, x + nx * in, y + ny * in, px + pnx * in, py + pny * in, color, color);
                quad(px + pnx * in, py + pny * in, x + nx * in, y + ny * in, x + nx * out, y + ny * out, px + pnx * out, py + pny * out, color, color & 0xffffff);
                quad(px - pnx * in, py - pny * in, x - nx * in, y - ny * in, x - nx * out, y - ny * out, px - pnx * out, py - pny * out, color, color & 0xffffff);
            } else shape(color, .8f, x, y);
            px = x; py = y; pnx = nx; pny = ny;
        }
    }

    // ---- smooth shapes: a solid inside and one screen pixel of fading edge ----
    private static float half = .25f;
    private static final float[] ox = new float[256], oy = new float[256], nx = new float[256], ny = new float[256], mx = new float[256], my = new float[256];

    private static float[] box(float x, float y, float w, float h) { return new float[]{x, y, x + w, y, x + w, y + h, x, y + h}; }
    private static void rect(float x, float y, float w, float h, float r, int color) {
        r = Math.min(r, Math.min(w, h) / 2);
        if (w <= 0 || h <= 0) return;
        float iw = w - 2 * r, ih = h - 2 * r;
        if (iw < .001f && ih < .001f) shape(color, r, x + r, y + r);
        else if (iw < .001f) shape(color, r, x + r, y + r, x + r, y + r + ih);
        else if (ih < .001f) shape(color, r, x + r, y + r, x + r + iw, y + r);
        else shape(color, r, box(x + r, y + r, iw, ih));
    }
    /** The outline of a convex shape grown by r with round corners: a point gives a circle, two points a pill. */
    private static int outline(float r, float[] p) {
        int n = p.length / 2, m = 0;
        double turn = Math.PI * 2 / Math.max(12, Math.min(48, Math.ceil(9 * Math.sqrt(Math.max(.1, r / half)))));
        if (n == 1) {
            int k = (int) Math.round(Math.PI * 2 / turn);
            for (int i = 0; i < k; i++) m = point(m, p[0], p[1], Math.PI * 2 * i / k);
            return m;
        }
        float area = 0;
        for (int i = 0; i < n; i++) { int j = (i + 1) % n; area += p[i * 2] * p[j * 2 + 1] - p[j * 2] * p[i * 2 + 1]; }
        int dir = area < 0 ? -1 : 1;
        for (int c = 0; c < n; c++) {
            int i = dir > 0 ? c : n - 1 - c, before = (i - dir + n) % n, after = (i + dir + n) % n;
            double a = Math.atan2(-(p[i * 2] - p[before * 2]), p[i * 2 + 1] - p[before * 2 + 1]);
            double b = Math.atan2(-(p[after * 2] - p[i * 2]), p[after * 2 + 1] - p[i * 2 + 1]), sweep = b - a;
            while (sweep < -1e-4) sweep += Math.PI * 2;
            while (sweep > Math.PI * 2) sweep -= Math.PI * 2;
            int k = r <= 0 ? 1 : Math.max(1, (int) Math.ceil(sweep / turn));
            int first = m;
            for (int j = 0; j <= k; j++) m = point(m, p[i * 2], p[i * 2 + 1], a + sweep * j / k);
            // A corner sharper than the fading edge meets in one point on the inside, so nothing overlaps there.
            double c1 = Math.cos(a), s1 = Math.sin(a), c2 = Math.cos(a + sweep), s2 = Math.sin(a + sweep), open = 1 + c1 * c2 + s1 * s2;
            for (int j = first; j < m; j++) {
                mx[j] = open < .2 ? 0 : (float) ((c1 + c2) / open);
                my[j] = open < .2 ? 0 : (float) ((s1 + s2) / open);
            }
        }
        return m;
    }
    private static int point(int m, float x, float y, double angle) {
        if (m == ox.length) return m;
        ox[m] = x; oy[m] = y; mx[m] = my[m] = 0; nx[m] = (float) Math.cos(angle); ny[m] = (float) Math.sin(angle);
        return m + 1;
    }
    private static void shape(int color, float r, float... p) {
        if (color >>> 24 == 0) return;
        int m = outline(r, p);
        float in = r - half, out = r + half;
        color(color);
        for (int i = 1; i + 1 < m; i++) { vertex(0, in); vertex(i, in); vertex(i + 1, in); }
        int clear = color & 0xffffff;
        for (int i = 0; i < m; i++) {
            int j = (i + 1) % m;
            color(color); vertex(i, in); vertex(j, in); color(clear); vertex(j, out);
            color(color); vertex(i, in); color(clear); vertex(j, out); vertex(i, out);
        }
    }
    private static float px(int i, float grow) { return ox[i] + (grow < 0 ? mx[i] : nx[i]) * grow; }
    private static float py(int i, float grow) { return oy[i] + (grow < 0 ? my[i] : ny[i]) * grow; }
    private static void vertex(int i, float grow) { GL11.glVertex2f(px(i, grow), py(i, grow)); }
    private static void quad(float ax, float ay, float bx, float by, float cx, float cy, float dx, float dy, int near, int far) {
        color(near); GL11.glVertex2f(ax, ay); GL11.glVertex2f(bx, by); color(far); GL11.glVertex2f(cx, cy);
        color(near); GL11.glVertex2f(ax, ay); color(far); GL11.glVertex2f(cx, cy); GL11.glVertex2f(dx, dy);
    }
    private static void color(int argb) {
        GL11.glColor4f((argb >> 16 & 255) / 255f, (argb >> 8 & 255) / 255f, (argb & 255) / 255f, (argb >>> 24) / 255f);
    }

    /** The button with its icon left open. Side -1 or 1 draws one half of it, 0 all of it. */
    private static void ring(float cx, float cy, float corner, float[] hole, float pen, int side, float fromX, float fromY, int color) {
        if (color >>> 24 == 0) return;
        float reach = BUTTON - corner;
        float[] body = box(cx - reach, cy - reach, reach * 2, reach * 2);
        int n = 120;
        float[][] at = new float[n + 1][];
        for (int i = 0; i <= n; i++) {
            double a = Math.PI * 2 * (i % n) / n;
            float dx = (float) Math.cos(a), dy = (float) Math.sin(a);
            float stop = side != 0 && dx * -side > 1e-4 ? (cx - fromX) / dx : 99;
            float[] d = {hit(hole, pen - half, fromX, fromY, dx, dy), hit(hole, pen + half, fromX, fromY, dx, dy),
                Math.min(stop, hit(body, corner - half, fromX, fromY, dx, dy)), Math.min(stop, hit(body, corner + half, fromX, fromY, dx, dy))};
            at[i] = new float[8];
            for (int k = 0; k < 4; k++) { at[i][k * 2] = fromX + dx * d[k]; at[i][k * 2 + 1] = fromY + dy * d[k]; }
        }
        int clear = color & 0xffffff;
        for (int i = 0; i < n; i++) {
            float[] a = at[i], b = at[i + 1];
            quad(a[2], a[3], b[2], b[3], b[0], b[1], a[0], a[1], color, clear);
            quad(a[2], a[3], b[2], b[3], b[4], b[5], a[4], a[5], color, color);
            quad(a[4], a[5], b[4], b[5], b[6], b[7], a[6], a[7], color, clear);
        }
    }
    /** How far a ray from inside the shape goes before it leaves the shape grown by r. */
    private static float hit(float[] p, float r, float x, float y, float dx, float dy) {
        float low = 0, high = 30;
        for (int i = 0; i < 22; i++) {
            float t = (low + high) / 2;
            if (distance(p, x + dx * t, y + dy * t) < r) low = t; else high = t;
        }
        return low;
    }
    private static float distance(float[] p, float x, float y) {
        int n = p.length / 2;
        float best = Float.MAX_VALUE;
        boolean in = true;
        int sign = 0;
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            float ex = p[j * 2] - p[i * 2], ey = p[j * 2 + 1] - p[i * 2 + 1], qx = x - p[i * 2], qy = y - p[i * 2 + 1];
            float length = ex * ex + ey * ey, t = length == 0 ? 0 : Math.max(0, Math.min(1, (qx * ex + qy * ey) / length));
            float ax = qx - ex * t, ay = qy - ey * t, cross = ex * qy - ey * qx;
            best = Math.min(best, ax * ax + ay * ay);
            int s = cross > 0 ? 1 : cross < 0 ? -1 : 0;
            if (length == 0) in = false;
            else if (sign == 0) sign = s;
            else if (s != 0 && s != sign) in = false;
        }
        float d = (float) Math.sqrt(best);
        return in ? -d : d;
    }

    // ---- pictures ----
    private static int artTexture, backTexture, artSide;
    private static float backU, backV;
    private static MediaArt artOf, backOf;
    private static long backKey;

    private static void prepare(MediaArt art, HudOptions o, float unit, float width, float height, boolean back) {
        int side = Math.max(16, Math.min(512, Math.round(ART * unit)));
        if (o.on(MEDIA_ART) && (art != artOf || side != artSide)) {
            artTexture = upload(artTexture, side, side, art.square(side));
            artOf = art; artSide = side;
        }
        if (!back) return;
        int blur = o.get(MEDIA_BLUR);
        // A blurred picture holds no fine detail, so it does not need one texel for every pixel.
        float dense = blur >= 4 ? 1 : Math.min(4, unit), bleed = blur * 3;
        int w = Math.round((width + 2 * bleed) * dense), h = Math.round((height + 2 * bleed) * dense);
        long key = (long) w << 32 | (long) h << 8 | blur;
        backU = bleed / (width + 2 * bleed);
        backV = bleed / (height + 2 * bleed);
        if (art == backOf && key == backKey) return;
        backTexture = upload(backTexture, w, h, art.backdrop(w, h, blur * dense));
        backOf = art; backKey = key;
    }
    private static int upload(int texture, int w, int h, ByteBuffer pixels) {
        GL11.glPushAttrib(GL11.GL_TEXTURE_BIT);
        GL11.glPushClientAttrib(GL11.GL_CLIENT_PIXEL_STORE_BIT);
        try {
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            if (texture == 0) texture = GL11.glGenTextures();
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
            GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, 1);
            GL11.glPixelStorei(GL11.GL_UNPACK_ROW_LENGTH, 0);
            GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_ROWS, 0);
            GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_PIXELS, 0);
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, w, h, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixels);
        } finally {
            GL11.glPopClientAttrib();
            GL11.glPopAttrib();
        }
        return texture;
    }
    private static void picture(int texture, float x, float y, float w, float h, float r, float u, float v, int color) {
        r = Math.max(0, Math.min(r, Math.min(w, h) / 2));
        int m = r * 2 >= Math.min(w, h) - .001f && Math.abs(w - h) < .001f ? outline(r, new float[]{x + r, y + r})
            : outline(r, box(x + r, y + r, w - 2 * r, h - 2 * r));
        float in = r - half, out = r + half;
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
        GL11.glBegin(GL11.GL_TRIANGLES);
        color(color);
        for (int i = 1; i + 1 < m; i++) { mapped(0, in, x, y, w, h, u, v); mapped(i, in, x, y, w, h, u, v); mapped(i + 1, in, x, y, w, h, u, v); }
        int clear = color & 0xffffff;
        for (int i = 0; i < m; i++) {
            int j = (i + 1) % m;
            color(color); mapped(i, in, x, y, w, h, u, v); mapped(j, in, x, y, w, h, u, v); color(clear); mapped(j, out, x, y, w, h, u, v);
            color(color); mapped(i, in, x, y, w, h, u, v); color(clear); mapped(j, out, x, y, w, h, u, v); mapped(i, out, x, y, w, h, u, v);
        }
        GL11.glEnd();
        GL11.glDisable(GL11.GL_TEXTURE_2D);
    }
    private static void mapped(int i, float grow, float x, float y, float w, float h, float u, float v) {
        float px = px(i, grow), py = py(i, grow);
        GL11.glTexCoord2f(u + (px - x) / w * (1 - 2 * u), v + (py - y) / h * (1 - 2 * v));
        GL11.glVertex2f(px, py);
    }

    // ---- colours ----
    private static int alpha(int color, float amount) { return Math.round(255 * Math.max(0, Math.min(1, amount))) << 24 | color & 0xffffff; }
    private static int fade(int color, float amount) { return Math.round((color >>> 24) * amount) << 24 | color & 0xffffff; }
    private static int lighten(int color) {
        int r = color >> 16 & 255, g = color >> 8 & 255, b = color & 255;
        return color & 0xff000000 | r + Math.round((255 - r) * .18f) << 16 | g + Math.round((255 - g) * .18f) << 8 | b + Math.round((255 - b) * .18f);
    }
    static int adjust(int color, float saturation, float lightness) {
        float r = (color >> 16 & 255) / 255f, g = (color >> 8 & 255) / 255f, b = (color & 255) / 255f;
        float max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b)), delta = max - min, l = (max + min) / 2;
        float s = delta == 0 ? 0 : delta / (1 - Math.abs(2 * l - 1)), h = 0;
        if (delta != 0) h = max == r ? 60 * (((g - b) / delta % 6 + 6) % 6) : max == g ? 60 * ((b - r) / delta + 2) : 60 * ((r - g) / delta + 4);
        s = Math.max(0, Math.min(1, s * saturation));
        l = Math.max(0, Math.min(1, lightness >= 0 ? l + (1 - l) * lightness : l * (1 + lightness)));
        float c = (1 - Math.abs(2 * l - 1)) * s, x = c * (1 - Math.abs(h / 60 % 2 - 1)), m = l - c / 2;
        int part = (int) (h / 60) % 6;
        float[][] all = {{c, x, 0}, {x, c, 0}, {0, c, x}, {0, x, c}, {x, 0, c}, {c, 0, x}};
        float[] rgb = all[part];
        return 0xff000000 | Math.round((rgb[0] + m) * 255) << 16 | Math.round((rgb[1] + m) * 255) << 8 | Math.round((rgb[2] + m) * 255);
    }
}
