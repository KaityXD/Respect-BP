package kat.respect.b2.render;

import kat.respect.b2.gui.RenderUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.joml.Vector4i;

import java.util.Stack;

public class Blaze3DRenderer2D implements IRenderer2D {

    private GuiGraphicsExtractor graphics;
    private float currentScale = 1.0f;
    private float currentAlpha = 1.0f;

    private int scissorDepth = 0;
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
        this.scissorDepth = 0;
        this.saveStack.clear();
        if (graphics != null) {
            graphics.pose().pushMatrix();
            graphics.pose().scale(scale, scale);
        }
    }

    @Override
    public void end() {
        while (scissorDepth > 0) {
            popScissor();
        }
        saveStack.clear();
        if (graphics != null) {
            graphics.pose().popMatrix();
        }
        this.currentScale = 1.0f;
        this.currentAlpha = 1.0f;
    }

    @Override
    public void save() {
        saveStack.push(scissorDepth);
    }

    @Override
    public void restore() {
        if (!saveStack.isEmpty()) {
            int targetDepth = saveStack.pop();
            while (scissorDepth > targetDepth) {
                popScissor();
            }
        }
    }

    @Override
    public void pushScissor(float x, float y, float w, float h) {
        if (graphics == null || w <= 0 || h <= 0) return;
        int x1 = (int) Math.floor(x);
        int y1 = (int) Math.floor(y);
        int x2 = (int) Math.ceil(x + w);
        int y2 = (int) Math.ceil(y + h);
        scissorDepth++;
        graphics.enableScissor(x1, y1, x2, y2);
    }

    @Override
    public void popScissor() {
        if (graphics == null || scissorDepth <= 0) return;
        scissorDepth--;
        graphics.disableScissor();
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
        if ((align & 2) != 0) {
            drawX = x - tw / 2f;
        } else if ((align & 4) != 0) {
            drawX = x - tw;
        }
        float drawY = y;
        if ((align & 16) != 0) {
            drawY = y - font.lineHeight / 2f;
        } else if ((align & 32) != 0) {
            drawY = y - font.lineHeight;
        }
        graphics.text(font, text, (int) drawX, (int) drawY, applyAlpha(argb), false);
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
    public void drawLine(float x1, float y1, float x2, float y2, float lineW, int argb) {
        if (graphics == null) return;
        float dx = x2 - x1;
        float dy = y2 - y1;
        float len = (float) Math.hypot(dx, dy);
        if (len <= 0) return;
        float minX = Math.min(x1, x2);
        float minY = Math.min(y1, y2);
        float w = Math.max(Math.abs(dx), lineW);
        float h = Math.max(Math.abs(dy), lineW);
        fillRect(minX, minY, w, h, argb);
    }

    @Override
    public int loadTexture(String resourcePath) {
        return 0;
    }

    @Override
    public void drawImage(int imgId, float x, float y, float w, float h, float alpha) {

    }
}
