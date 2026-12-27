package gg.gore.client.hud;

import gg.gore.client.performance.BulkVertices;
import gg.gore.client.performance.RenderOptions;
import gg.gore.client.performance.TextLines;
import gg.gore.client.performance.p05.AsciiWidthOwner;
import gg.gore.client.performance.p05.GlyphQuad;
import gg.gore.client.performance.p05.ScopedTextureJournal;
import gg.gore.client.mixin.ParticleBufferAccess;
import java.nio.ByteOrder;
import net.minecraft.client.render.TextRenderer;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.client.render.texture.TextureManager;
import net.minecraft.client.render.vertex.BufferBuilder;
import net.minecraft.client.render.vertex.DefaultVertexFormat;
import net.minecraft.client.render.vertex.Tesselator;
import net.minecraft.resource.Identifier;
import org.lwjgl.opengl.GL11;

public final class HudTextBatch {
    private static final int MAX_GLYPHS = 256;
    private static final boolean RELATIVE_LAYOUT = Boolean.getBoolean("gore.performance.p05RelativeGlyphLayout")
            && !Boolean.getBoolean("gore.performance.p05RelativeGlyphLayout.forceOff");
    private static final boolean PACKED_GLYPHS = !Boolean.getBoolean("gore.performance.p05PackedGlyphs.forceOff")
            && ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN;
    private static final boolean JOURNAL = Boolean.getBoolean("gore.performance.p05HudJournal")
            && !Boolean.getBoolean("gore.performance.p05HudJournal.forceOff");
    private static final ScopedTextureJournal textureJournal = JOURNAL ? new ScopedTextureJournal() : null;
    private static final int[] packedScratch = PACKED_GLYPHS ? new int[GlyphQuad.INTS] : null;
    private static TextRenderer active;
    private static TextureManager textures;
    private static Identifier atlas;
    private static TextureManager boundTextures;
    private static Identifier boundAtlas;
    private static BufferBuilder vertices;
    private static int glyphs;
    private static float red, green, blue, alpha;
    private static int fontGeneration;
    private static CachedLine recording;

    private static final boolean LAYERS = !Boolean.getBoolean("gore.performance.textLayers.forceOff");
    private static TextRenderer layer;
    private static float layerRed, layerGreen, layerBlue, layerAlpha;

    private HudTextBatch() {}

    /**
     * One pass of any line of text, colour codes included, as one draw instead of one per letter.
     * Lines with strike-through or underline stay vanilla: those use the same buffer in the middle of the line.
     */
    public static boolean beginLayer(TextRenderer text, String line, float r, float g, float b, float a) {
        if (!LAYERS || layer != null || active != null || line.length() < 2 || text.getUnicode()
                || !RenderOptions.Feature.HUD.enabled() || ruled(line) || AsciiWidthOwner.reloadPending(text)
                || ((ParticleBufferAccess) Tesselator.getInstance().getBuffer()).gore$p05Building()) return false;
        layer = text;
        layerColor(r, g, b, a);
        return true;
    }

    static boolean ruled(String line) {
        for (int i = line.indexOf('\u00a7'); i >= 0 && i + 1 < line.length(); i = line.indexOf('\u00a7', i + 1)) {
            char code = line.charAt(i + 1);
            if (code == 'm' || code == 'n' || code == 'M' || code == 'N') return true;
        }
        return false;
    }

    public static boolean isLayer(TextRenderer text) { return layer == text; }

    /** The text renderer sends a colour code straight to GL and keeps no copy, so remember it here. */
    public static void layerColor(float r, float g, float b, float a) {
        layerRed = r;
        layerGreen = g;
        layerBlue = b;
        layerAlpha = a;
    }

    public static void layerGlyph(TextureManager manager, Identifier font, int index, int advance, float x, float y) {
        glyph(manager, font, index, advance, x, y, layerRed, layerGreen, layerBlue, layerAlpha, null);
    }

    /** Draws what is waiting and hands the current colour to GL, for a letter that vanilla draws itself. */
    public static void breakLayer() {
        flush();
        boundTextures = null;
        boundAtlas = null;
        if (textureJournal != null) textureJournal.barrier();
        GlStateManager.color4f(layerRed, layerGreen, layerBlue, layerAlpha);
    }

    public static void endLayer() {
        layer = null;
        breakLayer();
    }

    static boolean supports(TextRenderer text, String label) {
        if (text.getUnicode() || text.isBidirectional()) return false;
        int end = label.endsWith("§r") ? label.length() - 2 : label.length();
        for (int i = 0; i < end; i++) {
            char ch = label.charAt(i);
            if (ch < ' ' || ch > '~') return false;
        }
        return true;
    }

    public static void fontReloaded() {
        fontGeneration++;
        boundTextures = null;
        boundAtlas = null;
        if (textureJournal != null) textureJournal.barrier();
    }

    public static int fontGeneration() { return fontGeneration; }

    public static int drawName(TextRenderer text, String name, int x, int y, int color) {
        if (AsciiWidthOwner.reloadPending(text) || !supports(text, name)) return text.draw(name, x, y, color);
        begin(text);
        try {
            return text.draw(name, x, y, color);
        } finally {
            end();
        }
    }

    /** One bounded, logical-pixel geometry cache per HUD widget. */
    static final class CachedLine {
        private static final int MAX_CHARACTERS = 48;
        private static final int STRIDE = 8;
        private final float[] data = new float[MAX_CHARACTERS * 2 * STRIDE];
        private final int[][] packed = PACKED_GLYPHS ? new int[MAX_CHARACTERS * 2][] : null;
        private String content;
        private int count;
        private boolean integral;
        private int x, y, generation, scale;
        private TextRenderer renderer;
        private TextureManager manager;
        private Identifier font;

        void draw(TextRenderer text, String label, int left, int top, int guiScale) {
            if (TextLines.ON || AsciiWidthOwner.reloadPending(text) || label.length() > MAX_CHARACTERS || !supports(text, label)) {
                end();
                text.drawWithShadow(label, left, top, 0xffeaf1f7);
                return;
            }
            begin(text);
            boolean sameOrigin = x == left && y == top;
            boolean translate = RELATIVE_LAYOUT && integral && safeOrigin(left) && safeOrigin(top);
            if (renderer == text && generation == fontGeneration && (sameOrigin || translate) &&
                scale == guiScale && label.equals(content)) {
                GlStateManager.enableAlphaTest();
                for (int i = 0; i < count; i += STRIDE) {
                    glyph(manager, font, (int) data[i], (int) data[i+1],
                        sameOrigin ? data[i+2] : data[i+2] + (left-x),
                        sameOrigin ? data[i+3] : data[i+3] + (top-y),
                        data[i+4], data[i+5], data[i+6], data[i+7],
                        sameOrigin && packed != null ? packed[i/STRIDE] : null);
                }
                return;
            }
            renderer = text;
            generation = fontGeneration;
            x = left;
            y = top;
            scale = guiScale;
            content = label;
            count = 0;
            integral = safeOrigin(left) && safeOrigin(top);
            recording = this;
            try {
                text.drawWithShadow(label, left, top, 0xffeaf1f7);
            } finally {
                recording = null;
            }
        }

        private void add(TextureManager textures, Identifier atlas, int index, int advance,
                float left, float top, float r, float g, float b, float a) {
            if (count == data.length || (count != 0 && (manager != textures || font != atlas))) {
                content = null;
                return;
            }
            if (integral && (!safeOrigin(left) || !safeOrigin(top))) integral = false;
            manager = textures;
            font = atlas;
            if (packed != null) {
                int slot = count/STRIDE;
                if (packed[slot] == null) packed[slot] = new int[GlyphQuad.INTS];
                GlyphQuad.pack(packed[slot], index, advance, left, top, r, g, b, a, 0, 0, 0);
            }
            data[count++] = index;
            data[count++] = advance;
            data[count++] = left;
            data[count++] = top;
            data[count++] = r;
            data[count++] = g;
            data[count++] = b;
            data[count++] = a;
        }

        private static boolean safeOrigin(float value) {
            return value >= -8192f && value <= 8192f && value == (int) value;
        }
    }

    static void begin(TextRenderer text) {
        if (TextLines.ON) return; // every line is one draw already
        active = text;
    }

    public static boolean isActive(TextRenderer text) {
        return active == text && !AsciiWidthOwner.reloadPending(text);
    }

    public static void glyph(TextureManager manager, Identifier font, int index, int advance,
                             float x, float y, float r, float g, float b, float a) {
        glyph(manager, font, index, advance, x, y, r, g, b, a, null);
    }

    private static void glyph(TextureManager manager, Identifier font, int index, int advance,
                             float x, float y, float r, float g, float b, float a, int[] retained) {
        if (recording != null) recording.add(manager, font, index, advance, x, y, r, g, b, a);
        if (glyphs == MAX_GLYPHS || (atlas != null && (atlas != font || textures != manager))) flush();
        if (vertices == null) {
            textures = manager;
            atlas = font;
            vertices = Tesselator.getInstance().getBuffer();
            vertices.begin(GL11.GL_QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        }

        // Keep the bitmap font's per-glyph spacing and sampling inset at the atlas edges.
        float left = (index % 16) * 8;
        float top = (index / 16) * 8;
        float width = advance - 0.01f - 1.0f;
        float height = 7.99f;
        red = r;
        green = g;
        blue = b;
        alpha = a;
        if (PACKED_GLYPHS && appendPackedGlyph(index, advance, x, y, r, g, b, a, retained)) {
            glyphs++;
            return;
        }
        commit();
        vertex(x, y, left, top);
        vertex(x, y + height, left, top + height);
        vertex(x + width, y + height, left + width, top + height);
        vertex(x + width, y, left + width, top);
        glyphs++;
    }

    private static boolean appendPackedGlyph(int index, int advance, float x, float y,
            float r, float g, float b, float a, int[] retained) {
        if (vertices.getFormat() != DefaultVertexFormat.POSITION_TEX_COLOR
                || vertices.getFormat().getIntSize() != 6 || vertices.getFormat().getElementCount() != 3
                || vertices.getFormat().getElement(0) != DefaultVertexFormat.POSITION_ELEMENT
                || vertices.getFormat().getElement(1) != DefaultVertexFormat.UV0_ELEMENT
                || vertices.getFormat().getElement(2) != DefaultVertexFormat.COLOR_ELEMENT
                || vertices.getDrawMode() != GL11.GL_QUADS) return false;
        ParticleBufferAccess access = (ParticleBufferAccess) vertices;
        if (!access.gore$p05Building() || access.gore$p05Uncolored() || access.gore$p05ElementIndex() != 0) return false;
        double ox = access.gore$p05OffsetX(), oy = access.gore$p05OffsetY(), oz = access.gore$p05OffsetZ();
        if (retained == null || Double.doubleToRawLongBits(ox) != 0 || Double.doubleToRawLongBits(oy) != 0
                || Double.doubleToRawLongBits(oz) != 0) {
            retained = packedScratch;
            GlyphQuad.pack(retained, index, advance, x, y, r, g, b, a, ox, oy, oz);
        }
        System.arraycopy(retained, 0, waiting, used, GlyphQuad.INTS);
        used += GlyphQuad.INTS;
        return true;
    }

    private static void vertex(float x, float y, float u, float v) {
        vertices.vertex(x, y, 0).texture(u / 128f, v / 128f).color(red, green, blue, alpha).nextVertex();
    }

    static void end() {
        active = null;
        try {
            flush();
        } finally {
            boundTextures = null;
            boundAtlas = null;
            if (textureJournal != null) textureJournal.barrier();
        }
    }

    /** Letters wait here, so a line goes to the buffer in one copy. */
    private static final int[] waiting = PACKED_GLYPHS ? new int[MAX_GLYPHS * GlyphQuad.INTS] : null;
    private static int used;

    private static void commit() {
        if (used == 0) return;
        BulkVertices.append(vertices, waiting, used, 6);
        used = 0;
    }

    private static void flush() {
        if (vertices == null) return;
        commit();
        try {
            boolean reuse = RenderOptions.Feature.GL_STATE.enabled();
            boolean bind = !reuse || (textureJournal != null ? textureJournal.requiresBind(textures, atlas)
                    : boundTextures != textures || boundAtlas != atlas);
            if (bind) {
                textures.bind(atlas);
                if (textureJournal != null) textureJournal.bound(textures, atlas);
                else {
                    boundTextures = textures;
                    boundAtlas = atlas;
                }
            }
            Tesselator.getInstance().end();
            GlStateManager.color4f(red, green, blue, alpha);
        } finally {
            vertices = null;
            atlas = null;
            textures = null;
            glyphs = 0;
        }
    }
}
