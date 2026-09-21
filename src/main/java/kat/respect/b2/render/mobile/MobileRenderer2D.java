package kat.respect.b2.render.mobile;

import kat.respect.b2.render.IRenderer2D;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.joml.Matrix4f;

import java.util.ArrayDeque;
import java.util.Deque;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL12.GL_CLAMP_TO_EDGE;
import static org.lwjgl.opengl.GL30.*;
import static org.lwjgl.opengl.GL33.*;

public class MobileRenderer2D implements IRenderer2D {

    private final MobileDraw2D draw2D = MobileDraw2D.getInstance();
    private final Deque<Matrix4f> matrixStack = new ArrayDeque<>();
    private final Deque<Integer> scissorSaveStack = new ArrayDeque<>();
    private Matrix4f currentModel = new Matrix4f();
    private float globalAlpha = 1.0f;
    private float globalScale = 1.0f;
    private int scissorDepth = 0;
    private GuiGraphicsExtractor graphics;

    public void setGraphics(GuiGraphicsExtractor graphics) {
        this.graphics = graphics;
    }

    public MobileDraw2D getDraw2D() {
        return draw2D;
    }

    private int applyAlpha(int argb) {
        if (globalAlpha >= 0.999f) return argb;
        int a = (argb >> 24) & 0xFF;
        int r = (argb >> 16) & 0xFF;
        int g = (argb >> 8) & 0xFF;
        int b = argb & 0xFF;
        a = Math.max(0, Math.min(255, (int) (a * globalAlpha)));
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    @Override
    public void begin(float screenW, float screenH, float scale, float alpha) {
        this.globalAlpha = Math.max(0f, Math.min(1f, alpha));
        this.globalScale = scale;
        this.currentModel = new Matrix4f().scale(scale, scale, 1.0f);
        this.matrixStack.clear();
        this.scissorSaveStack.clear();
        this.scissorDepth = 0;

        Matrix4f proj = new Matrix4f().ortho(0, screenW, screenH, 0, -1000, 1000);
        draw2D.beginFrame(proj);
    }

    @Override
    public void end() {
        draw2D.endFrame();
    }

    @Override
    public void save() {
        matrixStack.push(new Matrix4f(currentModel));
        scissorSaveStack.push(scissorDepth);
    }

    @Override
    public void restore() {
        if (!matrixStack.isEmpty()) {
            currentModel = matrixStack.pop();
        }
        if (!scissorSaveStack.isEmpty()) {
            int targetDepth = scissorSaveStack.pop();
            while (scissorDepth > targetDepth) {
                draw2D.popScissor();
                scissorDepth--;
            }
        }
    }

    @Override
    public void pushScissor(float x, float y, float w, float h) {
        if (w <= 0f || h <= 0f) return;
        draw2D.pushScissor(x * globalScale, y * globalScale, w * globalScale, h * globalScale);
        scissorDepth++;
    }

    @Override
    public void popScissor() {
        if (scissorDepth <= 0) return;
        scissorDepth--;
        draw2D.popScissor();
    }

    @Override
    public void fillRect(float x, float y, float w, float h, int argb) {
        draw2D.rect(currentModel, x, y, w, h, 0f, applyAlpha(argb));
    }

    @Override
    public void fillRounded(float x, float y, float w, float h, float radius, int argb) {
        draw2D.rect(currentModel, x, y, w, h, radius, applyAlpha(argb));
    }

    @Override
    public void fillRoundedTop(float x, float y, float w, float h, float radius, int argb) {
        draw2D.rect(currentModel, x, y, w, h, radius, radius, 0f, 0f, applyAlpha(argb));
    }

    @Override
    public void fillRoundedVarying(float x, float y, float w, float h, float tl, float tr, float br, float bl, int argb) {
        draw2D.rect(currentModel, x, y, w, h, tl, tr, br, bl, applyAlpha(argb));
    }

    @Override
    public void strokeRect(float x, float y, float w, float h, float lineW, int argb) {
        int c = applyAlpha(argb);
        fillRect(x, y, w, lineW, c);
        fillRect(x, y + h - lineW, w, lineW, c);
        fillRect(x, y + lineW, lineW, h - lineW * 2, c);
        fillRect(x + w - lineW, y + lineW, lineW, h - lineW * 2, c);
    }

    @Override
    public void strokeRounded(float x, float y, float w, float h, float radius, float lineW, int argb) {
        draw2D.outline(currentModel, x, y, w, h, radius, lineW, applyAlpha(argb));
    }

    @Override
    public void fillCircle(float cx, float cy, float radius, int argb) {
        draw2D.rect(currentModel, cx - radius, cy - radius, radius * 2f, radius * 2f, radius, applyAlpha(argb));
    }

    @Override
    public void fillGradient(float x, float y, float w, float h, float radius, int topArgb, int bottomArgb, boolean vertical) {
        int cTop = applyAlpha(topArgb);
        int cBottom = applyAlpha(bottomArgb);
        if (vertical) {
            draw2D.rect(currentModel, x, y, w, h, radius, radius, radius, radius, cTop, cTop, cBottom, cBottom);
        } else {
            draw2D.rect(currentModel, x, y, w, h, radius, radius, radius, radius, cTop, cBottom, cBottom, cTop);
        }
    }

    @Override
    public void drawLine(float x1, float y1, float x2, float y2, float lineW, int argb) {
        float dx = x2 - x1;
        float dy = y2 - y1;
        float len = (float) Math.hypot(dx, dy);
        if (len <= 0.001f) return;
        float angle = (float) Math.atan2(dy, dx);
        Matrix4f lineModel = new Matrix4f(currentModel).translate(x1, y1, 0f).rotateZ(angle);
        draw2D.rect(lineModel, 0f, -lineW * 0.5f, len, lineW, lineW * 0.5f, applyAlpha(argb));
    }

    @Override
    public void liquidGlass(float x, float y, float w, float h, float radius, int tint, float refractionStrength) {
        draw2D.liquidGlass(currentModel, x, y, w, h, radius, applyAlpha(tint), refractionStrength);
    }

    @Override
    public void drawShadow(float x, float y, float w, float h, float radius, int shadowArgb) {
        int color = applyAlpha(shadowArgb);
        draw2D.shadow(currentModel, x, y, w, h, radius, 8.0f, color);
    }

    @Override
    public void drawText(String text, float x, float y, float size, int argb, int align) {
        if (text == null || text.isEmpty()) return;
        draw2D.text(currentModel, text, x, y, size, applyAlpha(argb), align);
    }

    @Override
    public void drawTextShadow(String text, float x, float y, float size, int argb, int shadowArgb, int align) {
        if (text == null || text.isEmpty()) return;
        draw2D.text(currentModel, text, x + 0.75f, y + 0.75f, size, applyAlpha(shadowArgb), align);
        draw2D.text(currentModel, text, x, y, size, applyAlpha(argb), align);
    }

    @Override
    public float textWidth(String text, float size) {
        if (text == null || text.isEmpty()) return 0f;
        return draw2D.getFont().getStringWidth(text, size);
    }

    @Override
    public void drawChevronDown(float cx, float cy, float size, int argb) {
        int c = applyAlpha(argb);
        float half = size * 0.5f;
        float height = size * 0.35f;
        drawLine(cx - half, cy - height, cx, cy + height, 1.5f, c);
        drawLine(cx, cy + height, cx + half, cy - height, 1.5f, c);
    }

    @Override
    public void drawChevronRight(float cx, float cy, float size, int argb) {
        int c = applyAlpha(argb);
        float half = size * 0.5f;
        float width = size * 0.35f;
        drawLine(cx - width, cy - half, cx + width, cy, 1.5f, c);
        drawLine(cx + width, cy, cx - width, cy + half, 1.5f, c);
    }

    private static final java.util.Map<String, Integer> textureCache = new java.util.concurrent.ConcurrentHashMap<>();

    @Override
    public int loadTexture(String resourcePath) {
        if (resourcePath == null || resourcePath.isEmpty()) return 0;
        Integer cached = textureCache.get(resourcePath);
        if (cached != null) return cached;

        try {
            java.io.InputStream is = MobileRenderer2D.class.getResourceAsStream(resourcePath);
            if (is == null && !resourcePath.startsWith("/")) {
                is = MobileRenderer2D.class.getResourceAsStream("/" + resourcePath);
            }
            if (is == null) return 0;

            java.awt.image.BufferedImage img = javax.imageio.ImageIO.read(is);
            is.close();
            if (img == null) return 0;

            int w = img.getWidth();
            int h = img.getHeight();
            int[] pixels = new int[w * h];
            img.getRGB(0, 0, w, h, pixels, 0, w);

            java.nio.ByteBuffer buffer = org.lwjgl.system.MemoryUtil.memAlloc(w * h * 4);
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int pixel = pixels[y * w + x];
                    buffer.put((byte) ((pixel >> 16) & 0xFF));
                    buffer.put((byte) ((pixel >> 8) & 0xFF));
                    buffer.put((byte) (pixel & 0xFF));
                    buffer.put((byte) ((pixel >> 24) & 0xFF));
                }
            }
            buffer.flip();

            int texId = glGenTextures();
            glBindTexture(GL_TEXTURE_2D, texId);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);

            int prevSkipRows = glGetInteger(GL_UNPACK_SKIP_ROWS);
            int prevSkipPixels = glGetInteger(GL_UNPACK_SKIP_PIXELS);
            int prevAlignment = glGetInteger(GL_UNPACK_ALIGNMENT);
            glPixelStorei(GL_UNPACK_SKIP_ROWS, 0);
            glPixelStorei(GL_UNPACK_SKIP_PIXELS, 0);
            glPixelStorei(GL_UNPACK_ALIGNMENT, 1);

            glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, w, h, 0, GL_RGBA, GL_UNSIGNED_BYTE, buffer);

            glPixelStorei(GL_UNPACK_SKIP_ROWS, prevSkipRows);
            glPixelStorei(GL_UNPACK_SKIP_PIXELS, prevSkipPixels);
            glPixelStorei(GL_UNPACK_ALIGNMENT, prevAlignment);

            glBindTexture(GL_TEXTURE_2D, 0);
            org.lwjgl.system.MemoryUtil.memFree(buffer);

            textureCache.put(resourcePath, texId);
            return texId;
        } catch (Throwable t) {
            return 0;
        }
    }

    @Override
    public void drawImage(int imgId, float x, float y, float w, float h, float alpha) {
        if (imgId <= 0 || alpha <= 0.001f) return;
        draw2D.image(currentModel, imgId, x, y, w, h, 0f, alpha);
    }
}
