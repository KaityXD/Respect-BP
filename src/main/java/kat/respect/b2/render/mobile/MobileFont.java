package kat.respect.b2.render.mobile;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import kat.respect.b2.RespectB2Mod;
import org.joml.Matrix4f;
import org.lwjgl.BufferUtils;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL12.GL_CLAMP_TO_EDGE;
import static org.lwjgl.opengl.GL13.GL_TEXTURE0;
import static org.lwjgl.opengl.GL13.glActiveTexture;
import static org.lwjgl.opengl.GL33.*;

public class MobileFont extends MobileInstancedShader {

    public static class Glyph {
        public int unicode;
        public float advance;
        public float planeLeft, planeBottom, planeRight, planeTop;
        public float atlasLeft, atlasBottom, atlasRight, atlasTop;
        public boolean hasBounds;
    }

    private final Glyph[] asciiGlyphs = new Glyph[256];
    private final Map<Integer, Glyph> extendedGlyphs = new HashMap<>();

    private float emSize = 1.0f;
    private float lineHeight = 1.21f;
    private float ascender = 0.96875f;
    private float descender = -0.24121f;

    private float atlasWidth = 828f;
    private float atlasHeight = 828f;
    private float distanceRange = 8.0f;

    private int fontTexture = 0;
    private boolean metadataLoaded = false;

    public MobileFont() {
        super("gl/2d/font/font.frag", "gl/2d/font/font.vert", 116);

        new MobileAttributeBuilder()
                .stride(116)
                .mat4Attrib(0)
                .floatAttrib(4, 64)
                .floatAttrib(4, 80)
                .intAttrib(4, 96)
                .floatAttrib(1, 112);

        ensureLoaded();
    }

    public static InputStream getResource(String path) {
        String cleanPath = path.startsWith("/") ? path.substring(1) : path;
        String slashPath = "/" + cleanPath;

        InputStream is = MobileFont.class.getClassLoader().getResourceAsStream(cleanPath);
        if (is != null) return is;

        ClassLoader cl = Thread.currentThread().getContextClassLoader();
        if (cl != null) {
            is = cl.getResourceAsStream(cleanPath);
            if (is != null) return is;
        }

        is = MobileFont.class.getResourceAsStream(slashPath);
        if (is != null) return is;

        try {
            is = RespectB2Mod.class.getClassLoader().getResourceAsStream(cleanPath);
            if (is != null) return is;
            return RespectB2Mod.class.getResourceAsStream(slashPath);
        } catch (Throwable ignored) {
            return null;
        }
    }

    public synchronized void ensureLoaded() {
        if (!metadataLoaded) {
            loadMetadata();
        }
        if (fontTexture == 0) {
            loadTexture();
        }
    }

    private void loadMetadata() {
        String jsonPath = "assets/respect/mobile/fonts/inter.json";
        try (InputStream is = getResource(jsonPath)) {
            if (is == null) {
                System.err.println("[respect-mobile] Font json not found: " + jsonPath);
                return;
            }
            JsonObject root = JsonParser.parseReader(new InputStreamReader(is, StandardCharsets.UTF_8)).getAsJsonObject();

            if (root.has("atlas")) {
                JsonObject atlas = root.getAsJsonObject("atlas");
                atlasWidth = atlas.get("width").getAsFloat();
                atlasHeight = atlas.get("height").getAsFloat();
                if (atlas.has("distanceRange")) {
                    distanceRange = atlas.get("distanceRange").getAsFloat();
                }
            }

            if (root.has("metrics")) {
                JsonObject metrics = root.getAsJsonObject("metrics");
                if (metrics.has("emSize")) emSize = metrics.get("emSize").getAsFloat();
                if (metrics.has("lineHeight")) lineHeight = metrics.get("lineHeight").getAsFloat();
                if (metrics.has("ascender")) ascender = metrics.get("ascender").getAsFloat();
                if (metrics.has("descender")) descender = metrics.get("descender").getAsFloat();
            }

            int loadedCount = 0;
            if (root.has("glyphs")) {
                JsonArray glyphs = root.getAsJsonArray("glyphs");
                for (JsonElement el : glyphs) {
                    JsonObject gObj = el.getAsJsonObject();
                    Glyph g = new Glyph();
                    g.unicode = gObj.get("unicode").getAsInt();
                    g.advance = gObj.get("advance").getAsFloat();

                    if (gObj.has("planeBounds") && gObj.has("atlasBounds")) {
                        JsonObject pb = gObj.getAsJsonObject("planeBounds");
                        g.planeLeft = pb.get("left").getAsFloat();
                        g.planeBottom = pb.get("bottom").getAsFloat();
                        g.planeRight = pb.get("right").getAsFloat();
                        g.planeTop = pb.get("top").getAsFloat();

                        JsonObject ab = gObj.getAsJsonObject("atlasBounds");
                        g.atlasLeft = ab.get("left").getAsFloat();
                        g.atlasBottom = ab.get("bottom").getAsFloat();
                        g.atlasRight = ab.get("right").getAsFloat();
                        g.atlasTop = ab.get("top").getAsFloat();
                        g.hasBounds = true;
                    } else {
                        g.hasBounds = false;
                    }

                    if (g.unicode >= 0 && g.unicode < 256) {
                        asciiGlyphs[g.unicode] = g;
                    } else {
                        extendedGlyphs.put(g.unicode, g);
                    }
                    loadedCount++;
                }
            }
            metadataLoaded = true;
            System.out.println("[respect-mobile] Font metadata loaded: " + loadedCount + " glyphs");
        } catch (Exception e) {
            System.err.println("[respect-mobile] Failed to load font metadata: " + e.getMessage());
        }
    }

    private void loadTexture() {
        String pngPath = "assets/respect/mobile/fonts/inter.png";
        try (InputStream is = getResource(pngPath)) {
            if (is == null) {
                System.err.println("[respect-mobile] Font png not found: " + pngPath);
                return;
            }
            BufferedImage img = ImageIO.read(is);
            if (img == null) {
                System.err.println("[respect-mobile] Failed to decode font png: " + pngPath);
                return;
            }
            int w = img.getWidth();
            int h = img.getHeight();
            int[] pixels = new int[w * h];
            img.getRGB(0, 0, w, h, pixels, 0, w);

            ByteBuffer buf = BufferUtils.createByteBuffer(w * h * 4);
            for (int p : pixels) {
                buf.put((byte) ((p >> 16) & 0xFF)); // R
                buf.put((byte) ((p >> 8) & 0xFF));  // G
                buf.put((byte) (p & 0xFF));         // B
                buf.put((byte) 255);                // A
            }
            buf.flip();

            // The game leaves GL_UNPACK_* pixel store state and possibly a PBO bound after its own
            // texture uploads, which corrupts a raw glTexImage2D upload. Reset/restore around ours.
            try (MobileGlState state = new MobileGlState()) {
                int prevPbo = glGetInteger(org.lwjgl.opengl.GL21.GL_PIXEL_UNPACK_BUFFER_BINDING);
                int prevRowLength = glGetInteger(GL_UNPACK_ROW_LENGTH);
                int prevSkipPixels = glGetInteger(GL_UNPACK_SKIP_PIXELS);
                int prevSkipRows = glGetInteger(GL_UNPACK_SKIP_ROWS);
                int prevSkipImages = glGetInteger(org.lwjgl.opengl.GL12.GL_UNPACK_SKIP_IMAGES);
                int prevImageHeight = glGetInteger(org.lwjgl.opengl.GL12.GL_UNPACK_IMAGE_HEIGHT);
                int prevAlignment = glGetInteger(GL_UNPACK_ALIGNMENT);

                try {
                    org.lwjgl.opengl.GL15.glBindBuffer(org.lwjgl.opengl.GL21.GL_PIXEL_UNPACK_BUFFER, 0);
                    glPixelStorei(GL_UNPACK_ROW_LENGTH, 0);
                    glPixelStorei(GL_UNPACK_SKIP_PIXELS, 0);
                    glPixelStorei(GL_UNPACK_SKIP_ROWS, 0);
                    glPixelStorei(org.lwjgl.opengl.GL12.GL_UNPACK_SKIP_IMAGES, 0);
                    glPixelStorei(org.lwjgl.opengl.GL12.GL_UNPACK_IMAGE_HEIGHT, 0);
                    glPixelStorei(GL_UNPACK_ALIGNMENT, 1);

                    fontTexture = glGenTextures();
                    if (fontTexture == 0) {
                        System.err.println("[respect-mobile] glGenTextures returned 0 (OpenGL context not current?)");
                    } else {
                        glBindTexture(GL_TEXTURE_2D, fontTexture);
                        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
                        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
                        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
                        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
                        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAX_LEVEL, 0);
                        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, w, h, 0, GL_RGBA, GL_UNSIGNED_BYTE, buf);
                    }
                } finally {
                    org.lwjgl.opengl.GL15.glBindBuffer(org.lwjgl.opengl.GL21.GL_PIXEL_UNPACK_BUFFER, prevPbo);
                    glPixelStorei(GL_UNPACK_ROW_LENGTH, prevRowLength);
                    glPixelStorei(GL_UNPACK_SKIP_PIXELS, prevSkipPixels);
                    glPixelStorei(GL_UNPACK_SKIP_ROWS, prevSkipRows);
                    glPixelStorei(org.lwjgl.opengl.GL12.GL_UNPACK_SKIP_IMAGES, prevSkipImages);
                    glPixelStorei(org.lwjgl.opengl.GL12.GL_UNPACK_IMAGE_HEIGHT, prevImageHeight);
                    glPixelStorei(GL_UNPACK_ALIGNMENT, prevAlignment);
                }
            }
            System.out.println("[respect-mobile] Font texture loaded: id=" + fontTexture + ", " + w + "x" + h);
        } catch (Exception e) {
            System.err.println("[respect-mobile] Failed to load font texture: " + e.getMessage());
        }
    }

    public Glyph getGlyph(int unicode) {
        if (unicode >= 0 && unicode < 256) {
            Glyph g = asciiGlyphs[unicode];
            if (g != null) return g;
        }
        Glyph g = extendedGlyphs.get(unicode);
        if (g != null) return g;

        return switch (unicode) {
            case 8211, 8212, 8213 -> getGlyph('-');
            case 8216, 8217, 8218, 8242 -> getGlyph('\'');
            case 8220, 8221, 8222, 8243 -> getGlyph('"');
            case 8226, 8227, 8729 -> getGlyph('.');
            case 8230 -> getGlyph('.');
            case 8594 -> getGlyph('>');
            case 8592 -> getGlyph('<');
            default -> null;
        };
    }

    public float getStringWidth(String text, float size) {
        if (text == null || text.isEmpty()) return 0f;
        ensureLoaded();
        float w = 0f;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            Glyph g = getGlyph(c);
            if (g != null) {
                w += g.advance * size;
            } else {
                w += 0.5f * size;
            }
        }
        return w;
    }

    public float getStringHeight(float size) {
        return lineHeight * size;
    }

    public void drawString(Matrix4f model, String text, float x, float y, float size, int color, int align, float z) {
        if (text == null || text.isEmpty()) return;
        ensureLoaded();

        float totalW = getStringWidth(text, size);
        float penX = x;

        // Alignment bits: ALIGN_LEFT=1, ALIGN_CENTER=2, ALIGN_RIGHT=4
        if ((align & 2) != 0) {
            penX -= totalW * 0.5f;
        } else if ((align & 4) != 0) {
            penX -= totalW;
        }

        // Vertical alignment: ALIGN_TOP=8, ALIGN_MIDDLE=16, ALIGN_BOTTOM=32
        float baselineY;
        if ((align & 16) != 0) {
            baselineY = y + 0.32f * size;
        } else if ((align & 32) != 0) {
            baselineY = y - descender * size;
        } else {
            baselineY = y + ascender * size;
        }

        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == ' ') {
                Glyph space = getGlyph(' ');
                penX += (space != null ? space.advance : 0.274f) * size;
                continue;
            }

            Glyph g = getGlyph(c);
            if (g == null) {
                penX += 0.5f * size;
                continue;
            }

            if (g.hasBounds) {
                checkFlush();

                float qx = penX + g.planeLeft * size;
                float qy = baselineY - g.planeTop * size;
                float qw = (g.planeRight - g.planeLeft) * size;
                float qh = (g.planeTop - g.planeBottom) * size;

                float u = g.atlasLeft / atlasWidth;
                float v = (atlasHeight - g.atlasTop) / atlasHeight;
                float uw = (g.atlasRight - g.atlasLeft) / atlasWidth;
                float vh = (g.atlasTop - g.atlasBottom) / atlasHeight;

                int pos = buffer.position();
                model.get(pos, buffer);
                buffer.putFloat(pos + 64, qx);
                buffer.putFloat(pos + 68, qy);
                buffer.putFloat(pos + 72, qw);
                buffer.putFloat(pos + 76, qh);
                buffer.putFloat(pos + 80, u);
                buffer.putFloat(pos + 84, v);
                buffer.putFloat(pos + 88, uw);
                buffer.putFloat(pos + 92, vh);
                buffer.putInt(pos + 96, color);
                buffer.putInt(pos + 100, color);
                buffer.putInt(pos + 104, color);
                buffer.putInt(pos + 108, color);
                buffer.putFloat(pos + 112, z);
                buffer.position(pos + 116);
                count++;
            }

            penX += g.advance * size;
        }
    }

    @Override
    public void flush() {
        if (count == 0) return;
        ensureLoaded();
        if (fontTexture == 0 || program <= 0) return;
        glUseProgram(program);
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, fontTexture);
        glBindSampler(0, 0);
        MobileGLUniforms.uniform1i(program, "tex", 0);
        MobileGLUniforms.uniform1f(program, "pxRange", distanceRange);
        glBindVertexArray(vao);
        glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, 4, flushBuffer());
        glBindTexture(GL_TEXTURE_2D, 0);
        glBindSampler(0, 0);
        glBindVertexArray(0);
        glUseProgram(0);
    }

    @Override
    public void cleanup() {
        super.cleanup();
        if (fontTexture != 0) {
            glDeleteTextures(fontTexture);
            fontTexture = 0;
        }
    }
}
