package kat.respect.b2.render;

import kat.respect.b2.gui.RenderUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.joml.Vector4i;

import java.util.Stack;

/**
 * Universal Blaze3D 2D renderer for Minecraft 26.2+ Vulkan, VulkanMod, and non-GL platforms.
 * Translates 2D vector calls to engine-native vertex buffers and pipeline passes.
 */
public class Blaze3DRenderer2D implements IRenderer2D {

    private GuiGraphicsExtractor graphics;
    private float currentScale = 1.0f;
    private float currentAlpha = 1.0f;

    private final Stack<Vector4i> scissorStack = new Stack<>();
    private final Stack<Integer> saveStack = new Stack<>();

    public void setGraphics(GuiGraphicsExtractor graphics) {
        this.graphics = graphics;
    }

    public GuiGraphicsExtractor getGraphics() {
        return this.graphics;
    }

    private int applyAlpha(int argb) {
        if (currentAlpha >= 1.0f) return argb;
        int a = (argb >> 24) & 0xFF;
        int scaledA = (int) (a * currentAlpha);
        return (scaledA << 24) | (argb & 0x00FFFFFF);
    }

    @Override
    public void begin(float screenW, float screenH, float scale, float alpha) {
        this.currentScale = scale;
        this.currentAlpha = alpha;
    }

    @Override
    public void end() {
        while (!scissorStack.isEmpty()) {
            popScissor();
        }
        saveStack.clear();
        this.currentScale = 1.0f;
        this.currentAlpha = 1.0f;
    }

    @Override
    public void save() {
        saveStack.push(scissorStack.size());
    }

    @Override
    public void restore() {
        if (!saveStack.isEmpty()) {
            int targetDepth = saveStack.pop();
            while (scissorStack.size() > targetDepth) {
                popScissor();
            }
        }
    }

    @Override
    public void pushScissor(float x, float y, float w, float h) {
        if (graphics == null || w <= 0 || h <= 0) return;
        int sx = (int) (x * currentScale);
        int sy = (int) (y * currentScale);
        int sw = (int) (w * currentScale);
        int sh = (int) (h * currentScale);

        Vector4i newRect = new Vector4i(sx, sy, sw, sh);
        if (!scissorStack.isEmpty()) {
            Vector4i prev = scissorStack.peek();
            int ix1 = Math.max(prev.x, newRect.x);
            int iy1 = Math.max(prev.y, newRect.y);
            int ix2 = Math.min(prev.x + prev.z, newRect.x + newRect.z);
            int iy2 = Math.min(prev.y + prev.w, newRect.y + newRect.w);
            newRect = new Vector4i(ix1, iy1, Math.max(0, ix2 - ix1), Math.max(0, iy2 - iy1));
        }
        scissorStack.push(newRect);
        graphics.enableScissor(newRect.x, newRect.y, newRect.x + newRect.z, newRect.y + newRect.w);
    }

    @Override
    public void popScissor() {
        if (graphics == null || scissorStack.isEmpty()) return;
        scissorStack.pop();
        if (scissorStack.isEmpty()) {
            graphics.disableScissor();
        } else {
            Vector4i prev = scissorStack.peek();
            graphics.enableScissor(prev.x, prev.y, prev.x + prev.z, prev.y + prev.w);
        }
    }

    @Override
    public void fillRect(float x, float y, float w, float h, int argb) {
        if (graphics == null || w <= 0 || h <= 0) return;
        RenderUtil.fillRect(graphics, (int) x, (int) y, (int) w, (int) h, applyAlpha(argb));
    }

    @Override
    public void fillRounded(float x, float y, float w, float h, float radius, int argb) {
        if (graphics == null || w <= 0 || h <= 0) return;
        RenderUtil.fillRounded(graphics, (int) x, (int) y, (int) w, (int) h, (int) radius, applyAlpha(argb));
    }

    @Override
    public void fillRoundedTop(float x, float y, float w, float h, float radius, int argb) {
        if (graphics == null || w <= 0 || h <= 0) return;
        RenderUtil.fillRoundedTop(graphics, (int) x, (int) y, (int) w, (int) h, (int) radius, applyAlpha(argb));
    }

    @Override
    public void fillRoundedVarying(float x, float y, float w, float h, float tl, float tr, float br, float bl, int argb) {
        if (graphics == null || w <= 0 || h <= 0) return;
        RenderUtil.fillRounded(graphics, (int) x, (int) y, (int) w, (int) h, (int) Math.max(tl, tr), applyAlpha(argb));
    }

    @Override
    public void strokeRect(float x, float y, float w, float h, float lineW, int argb) {
        if (graphics == null || w <= 0 || h <= 0) return;
        int c = applyAlpha(argb);
        int lw = Math.max(1, (int) lineW);
        RenderUtil.fillRect(graphics, (int) x, (int) y, (int) w, lw, c);
        RenderUtil.fillRect(graphics, (int) x, (int) (y + h - lw), (int) w, lw, c);
        RenderUtil.fillRect(graphics, (int) x, (int) (y + lw), lw, (int) (h - lw * 2), c);
        RenderUtil.fillRect(graphics, (int) (x + w - lw), (int) (y + lw), lw, (int) (h - lw * 2), c);
    }

    @Override
    public void strokeRounded(float x, float y, float w, float h, float radius, float lineW, int argb) {
        if (graphics == null || w <= 0 || h <= 0) return;
        int c = applyAlpha(argb);
        int lw = Math.max(1, (int) lineW);
        RenderUtil.fillRect(graphics, (int) (x + radius), (int) y, (int) (w - radius * 2), lw, c);
        RenderUtil.fillRect(graphics, (int) (x + radius), (int) (y + h - lw), (int) (w - radius * 2), lw, c);
        RenderUtil.fillRect(graphics, (int) x, (int) (y + radius), lw, (int) (h - radius * 2), c);
        RenderUtil.fillRect(graphics, (int) (x + w - lw), (int) (y + radius), lw, (int) (h - radius * 2), c);
    }

    @Override
    public void fillCircle(float cx, float cy, float radius, int argb) {
        if (graphics == null || radius <= 0) return;
        int r = (int) radius;
        RenderUtil.fillRounded(graphics, (int) (cx - r), (int) (cy - r), r * 2, r * 2, r, applyAlpha(argb));
    }

    @Override
    public void fillGradient(float x, float y, float w, float h, float radius, int topArgb, int bottomArgb, boolean vertical) {
        if (graphics == null || w <= 0 || h <= 0) return;
        int c1 = applyAlpha(topArgb);
        int c2 = applyAlpha(bottomArgb);
        if (vertical) {
            RenderUtil.fillGradientVertical(graphics, (int) x, (int) y, (int) w, (int) h, c1, c2);
        } else {
            RenderUtil.fillGradientHorizontal(graphics, (int) x, (int) y, (int) w, (int) h, c1, c2);
        }
    }

    @Override
    public void drawShadow(float x, float y, float w, float h, float radius, int shadowArgb) {
        if (graphics == null || w <= 0 || h <= 0) return;
        RenderUtil.drawShadow(graphics, (int) x, (int) y, (int) w, (int) h, (int) radius, applyAlpha(shadowArgb));
    }

    @Override
    public void drawText(String text, float x, float y, float size, int argb, int align) {
        if (graphics == null || text == null || text.isEmpty()) return;
        Font font = Minecraft.getInstance().font;
        int tw = font.width(text);
        float drawX = x;
        if ((align & 2) != 0) { // NVG_ALIGN_CENTER
            drawX = x - tw / 2f;
        } else if ((align & 4) != 0) { // NVG_ALIGN_RIGHT
            drawX = x - tw;
        }
        graphics.text(font, text, (int) drawX, (int) y, applyAlpha(argb), false);
    }

    @Override
    public void drawTextShadow(String text, float x, float y, float size, int argb, int shadowArgb, int align) {
        if (graphics == null || text == null || text.isEmpty()) return;
        drawText(text, x + 1f, y + 1f, size, shadowArgb, align);
        drawText(text, x, y, size, argb, align);
    }

    @Override
    public float textWidth(String text, float size) {
        if (text == null || text.isEmpty()) return 0f;
        Font font = Minecraft.getInstance().font;
        return font.width(text);
    }

    @Override
    public void drawChevronDown(float cx, float cy, float size, int argb) {
        if (graphics == null) return;
        int c = applyAlpha(argb);
        int s = (int) size;
        for (int i = 0; i < s; i++) {
            RenderUtil.fillRect(graphics, (int) (cx - s + i), (int) (cy - s / 2 + i), (s - i) * 2, 1, c);
        }
    }

    @Override
    public void drawChevronRight(float cx, float cy, float size, int argb) {
        if (graphics == null) return;
        int c = applyAlpha(argb);
        int s = (int) size;
        for (int i = 0; i < s; i++) {
            RenderUtil.fillRect(graphics, (int) (cx - s / 2 + i), (int) (cy - s + i), 1, (s - i) * 2, c);
        }
    }

    @Override
    public int loadTexture(String resourcePath) {
        return 0;
    }

    @Override
    public void drawImage(int imgId, float x, float y, float w, float h, float alpha) {
        // Fallback for textured quad
    }
}
