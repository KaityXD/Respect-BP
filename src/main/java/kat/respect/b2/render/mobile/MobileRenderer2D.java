package kat.respect.b2.render.mobile;

import kat.respect.b2.render.IRenderer2D;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.joml.Matrix4f;

import java.util.ArrayDeque;
import java.util.Deque;

public class MobileRenderer2D implements IRenderer2D {

    private final MobileDraw2D draw2D = MobileDraw2D.getInstance();
    private final Deque<Matrix4f> matrixStack = new ArrayDeque<>();
    private Matrix4f currentModel = new Matrix4f();
    private float globalAlpha = 1.0f;
    private float globalScale = 1.0f;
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
    }

    @Override
    public void restore() {
        if (!matrixStack.isEmpty()) {
            currentModel = matrixStack.pop();
        }
    }

    @Override
    public void pushScissor(float x, float y, float w, float h) {
        draw2D.pushScissor(x * globalScale, y * globalScale, w * globalScale, h * globalScale);
    }

    @Override
    public void popScissor() {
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
        strokeRect(x, y, w, h, lineW, argb);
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
        int base = applyAlpha(shadowArgb);
        int layers = 3;
        for (int i = 1; i <= layers; i++) {
            float expand = i * 1.5f;
            int alpha = (base >>> 24) / (layers * 2);
            int layerCol = (alpha << 24) | (base & 0x00FFFFFF);
            draw2D.rect(currentModel, x - expand, y - expand, w + expand * 2, h + expand * 2, radius + expand, layerCol);
        }
    }

    @Override
    public void drawText(String text, float x, float y, float size, int argb, int align) {
        if (text == null || text.isEmpty()) return;
        draw2D.flush();
        if (graphics != null) {
            Font font = Minecraft.getInstance().font;
            float tw = font.width(text);
            float drawX = x;
            if ((align & 2) != 0 || align == 1) drawX -= tw / 2f;
            else if ((align & 4) != 0 || align == 2) drawX -= tw;
            float drawY = y;
            if ((align & 16) != 0) drawY -= font.lineHeight / 2f;
            else if ((align & 32) != 0) drawY -= font.lineHeight;
            graphics.text(font, text, (int) drawX, (int) drawY, applyAlpha(argb), false);
        }
    }

    @Override
    public void drawTextShadow(String text, float x, float y, float size, int argb, int shadowArgb, int align) {
        if (text == null || text.isEmpty()) return;
        draw2D.flush();
        if (graphics != null) {
            Font font = Minecraft.getInstance().font;
            float tw = font.width(text);
            float drawX = x;
            if ((align & 2) != 0 || align == 1) drawX -= tw / 2f;
            else if ((align & 4) != 0 || align == 2) drawX -= tw;
            float drawY = y;
            if ((align & 16) != 0) drawY -= font.lineHeight / 2f;
            else if ((align & 32) != 0) drawY -= font.lineHeight;
            graphics.text(font, text, (int) (drawX + 1f), (int) (drawY + 1f), applyAlpha(shadowArgb), false);
            graphics.text(font, text, (int) drawX, (int) drawY, applyAlpha(argb), false);
        }
    }

    @Override
    public float textWidth(String text, float size) {
        if (text == null || text.isEmpty()) return 0f;
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.font == null) return text.length() * 6f;
        return mc.font.width(text);
    }

    @Override
    public void drawChevronDown(float cx, float cy, float size, int argb) {
        int c = applyAlpha(argb);
        int s = (int) size;
        for (int i = 0; i < s; i++) {
            draw2D.rect(currentModel, cx - s + i, cy - s / 2f + i, (s - i) * 2f, 1f, 0f, c);
        }
    }

    @Override
    public void drawChevronRight(float cx, float cy, float size, int argb) {
        int c = applyAlpha(argb);
        int s = (int) size;
        for (int i = 0; i < s; i++) {
            draw2D.rect(currentModel, cx - s / 2f + i, cy - s + i, 1f, (s - i) * 2f, 0f, c);
        }
    }

    @Override
    public int loadTexture(String resourcePath) {
        return 0;
    }

    @Override
    public void drawImage(int imgId, float x, float y, float w, float h, float alpha) {
    }
}
