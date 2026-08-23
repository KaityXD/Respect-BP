package kat.respect.b2.render;

import kat.respect.b2.nanovg.NanoVGService;
import org.lwjgl.nanovg.NVGColor;
import org.lwjgl.nanovg.NVGPaint;
import org.lwjgl.nanovg.NanoVG;
import org.lwjgl.system.MemoryUtil;

import java.io.InputStream;
import java.nio.ByteBuffer;

/**
 * NanoVG hardware-accelerated 2D renderer implementation.
 */
public class NanoVGRenderer2D implements IRenderer2D {

    private final NVGColor col1 = NVGColor.create();
    private final NVGColor col2 = NVGColor.create();
    private final NVGPaint paint = NVGPaint.create();
    private final float[] textBounds = new float[4];

    private long vg = -1L;

    public long getContext() {
        if (vg == -1L) {
            vg = NanoVGService.get();
        }
        return vg;
    }

    private void setColor(NVGColor c, int argb) {
        c.r(((argb >> 16) & 0xFF) / 255f);
        c.g(((argb >> 8) & 0xFF) / 255f);
        c.b((argb & 0xFF) / 255f);
        c.a(((argb >> 24) & 0xFF) / 255f);
    }

    private void setColor(NVGColor c, int argb, float alphaMul) {
        float a = Math.max(0f, Math.min(1f, alphaMul));
        c.r(((argb >> 16) & 0xFF) / 255f * a);
        c.g(((argb >> 8) & 0xFF) / 255f * a);
        c.b((argb & 0xFF) / 255f * a);
        c.a(((argb >> 24) & 0xFF) / 255f * a);
    }

    @Override
    public void begin(float screenW, float screenH, float scale, float alpha) {
        getContext();
        if (vg == -1L) return;
        NanoVG.nvgSave(vg);
        NanoVG.nvgGlobalAlpha(vg, alpha);
        NanoVG.nvgScale(vg, scale, scale);
    }

    @Override
    public void end() {
        if (vg == -1L) return;
        NanoVG.nvgRestore(vg);
    }

    @Override
    public void save() {
        if (vg == -1L) return;
        NanoVG.nvgSave(vg);
    }

    @Override
    public void restore() {
        if (vg == -1L) return;
        NanoVG.nvgRestore(vg);
    }

    @Override
    public void pushScissor(float x, float y, float w, float h) {
        if (vg == -1L || w <= 0 || h <= 0) return;
        NanoVG.nvgIntersectScissor(vg, x, y, w, h);
    }

    @Override
    public void popScissor() {
        if (vg == -1L) return;
        NanoVG.nvgResetScissor(vg);
    }

    @Override
    public void fillRect(float x, float y, float w, float h, int argb) {
        if (vg == -1L || w <= 0 || h <= 0) return;
        setColor(col1, argb);
        NanoVG.nvgBeginPath(vg);
        NanoVG.nvgRect(vg, x, y, w, h);
        NanoVG.nvgFillColor(vg, col1);
        NanoVG.nvgFill(vg);
    }

    @Override
    public void fillRounded(float x, float y, float w, float h, float radius, int argb) {
        if (vg == -1L || w <= 0 || h <= 0) return;
        setColor(col1, argb);
        NanoVG.nvgBeginPath(vg);
        if (radius > 0f) {
            NanoVG.nvgRoundedRect(vg, x, y, w, h, radius);
        } else {
            NanoVG.nvgRect(vg, x, y, w, h);
        }
        NanoVG.nvgFillColor(vg, col1);
        NanoVG.nvgFill(vg);
    }

    @Override
    public void fillRoundedTop(float x, float y, float w, float h, float radius, int argb) {
        if (vg == -1L || w <= 0 || h <= 0) return;
        setColor(col1, argb);
        NanoVG.nvgBeginPath(vg);
        if (radius > 0f) {
            NanoVG.nvgRoundedRectVarying(vg, x, y, w, h, radius, radius, 0f, 0f);
        } else {
            NanoVG.nvgRect(vg, x, y, w, h);
        }
        NanoVG.nvgFillColor(vg, col1);
        NanoVG.nvgFill(vg);
    }

    @Override
    public void fillRoundedVarying(float x, float y, float w, float h, float tl, float tr, float br, float bl, int argb) {
        if (vg == -1L || w <= 0 || h <= 0) return;
        setColor(col1, argb);
        NanoVG.nvgBeginPath(vg);
        NanoVG.nvgRoundedRectVarying(vg, x, y, w, h, tl, tr, br, bl);
        NanoVG.nvgFillColor(vg, col1);
        NanoVG.nvgFill(vg);
    }

    @Override
    public void strokeRect(float x, float y, float w, float h, float lineW, int argb) {
        if (vg == -1L || w <= 0 || h <= 0) return;
        setColor(col1, argb);
        NanoVG.nvgBeginPath(vg);
        NanoVG.nvgRect(vg, x, y, w, h);
        NanoVG.nvgStrokeColor(vg, col1);
        NanoVG.nvgStrokeWidth(vg, lineW);
        NanoVG.nvgStroke(vg);
    }

    @Override
    public void strokeRounded(float x, float y, float w, float h, float radius, float lineW, int argb) {
        if (vg == -1L || w <= 0 || h <= 0) return;
        setColor(col1, argb);
        NanoVG.nvgBeginPath(vg);
        if (radius > 0f) {
            NanoVG.nvgRoundedRect(vg, x, y, w, h, radius);
        } else {
            NanoVG.nvgRect(vg, x, y, w, h);
        }
        NanoVG.nvgStrokeColor(vg, col1);
        NanoVG.nvgStrokeWidth(vg, lineW);
        NanoVG.nvgStroke(vg);
    }

    @Override
    public void fillCircle(float cx, float cy, float radius, int argb) {
        if (vg == -1L || radius <= 0) return;
        setColor(col1, argb);
        NanoVG.nvgBeginPath(vg);
        NanoVG.nvgCircle(vg, cx, cy, radius);
        NanoVG.nvgFillColor(vg, col1);
        NanoVG.nvgFill(vg);
    }

    @Override
    public void fillGradient(float x, float y, float w, float h, float radius, int topArgb, int bottomArgb, boolean vertical) {
        if (vg == -1L || w <= 0 || h <= 0) return;
        setColor(col1, topArgb);
        setColor(col2, bottomArgb);
        NanoVG.nvgLinearGradient(vg,
                x, y,
                vertical ? x : x + w, vertical ? y + h : y,
                col1, col2, paint);
        NanoVG.nvgBeginPath(vg);
        if (radius > 0f) {
            NanoVG.nvgRoundedRect(vg, x, y, w, h, radius);
        } else {
            NanoVG.nvgRect(vg, x, y, w, h);
        }
        NanoVG.nvgFillPaint(vg, paint);
        NanoVG.nvgFill(vg);
    }

    @Override
    public void drawShadow(float x, float y, float w, float h, float radius, int shadowArgb) {
        if (vg == -1L || w <= 0 || h <= 0) return;
        float[] layers = { 4f, 3f, 2f, 1f };
        int[] alphas = { 6, 12, 20, 30 };
        for (int i = 0; i < layers.length; i++) {
            setColor(col1, shadowArgb, alphas[i] / 255f);
            if (radius > 0) {
                fillRounded(x - layers[i], y - layers[i], w + layers[i] * 2, h + layers[i] * 2, radius + layers[i] * 0.6f, shadowArgb & 0x00FFFFFF | (alphas[i] << 24));
            } else {
                fillRect(x - layers[i], y - layers[i], w + layers[i] * 2, h + layers[i] * 2, shadowArgb & 0x00FFFFFF | (alphas[i] << 24));
            }
        }
    }

    @Override
    public void drawText(String text, float x, float y, float size, int argb, int align) {
        if (vg == -1L || text == null || text.isEmpty()) return;
        setColor(col1, argb);
        NanoVG.nvgFontFace(vg, NanoVGService.FONT_NAME);
        NanoVG.nvgFontSize(vg, size);
        NanoVG.nvgTextAlign(vg, align);
        NanoVG.nvgFillColor(vg, col1);
        NanoVG.nvgText(vg, x, y, text);
    }

    @Override
    public void drawTextShadow(String text, float x, float y, float size, int argb, int shadowArgb, int align) {
        if (vg == -1L || text == null || text.isEmpty()) return;
        drawText(text, x + 1f, y + 1f, size, shadowArgb, align);
        drawText(text, x, y, size, argb, align);
    }

    @Override
    public float textWidth(String text, float size) {
        if (vg == -1L || text == null || text.isEmpty()) return 0f;
        NanoVG.nvgFontFace(vg, NanoVGService.FONT_NAME);
        NanoVG.nvgFontSize(vg, size);
        NanoVG.nvgTextBounds(vg, 0, 0, text, textBounds);
        return textBounds[2] - textBounds[0];
    }

    @Override
    public void drawChevronDown(float cx, float cy, float size, int argb) {
        if (vg == -1L) return;
        setColor(col1, argb);
        NanoVG.nvgBeginPath(vg);
        NanoVG.nvgMoveTo(vg, cx - size, cy - size * 0.55f);
        NanoVG.nvgLineTo(vg, cx + size, cy - size * 0.55f);
        NanoVG.nvgLineTo(vg, cx, cy + size * 0.55f);
        NanoVG.nvgClosePath(vg);
        NanoVG.nvgFillColor(vg, col1);
        NanoVG.nvgFill(vg);
    }

    @Override
    public void drawChevronRight(float cx, float cy, float size, int argb) {
        if (vg == -1L) return;
        setColor(col1, argb);
        NanoVG.nvgBeginPath(vg);
        NanoVG.nvgMoveTo(vg, cx - size * 0.55f, cy - size);
        NanoVG.nvgLineTo(vg, cx - size * 0.55f, cy + size);
        NanoVG.nvgLineTo(vg, cx + size * 0.55f, cy);
        NanoVG.nvgClosePath(vg);
        NanoVG.nvgFillColor(vg, col1);
        NanoVG.nvgFill(vg);
    }

    @Override
    public int loadTexture(String resourcePath) {
        if (vg == -1L) return 0;
        try (InputStream is = getClass().getResourceAsStream(resourcePath)) {
            if (is == null) return 0;
            byte[] bytes = is.readAllBytes();
            ByteBuffer buf = MemoryUtil.memAlloc(bytes.length);
            buf.put(bytes);
            buf.flip();
            int img = NanoVG.nvgCreateImageMem(vg, 0, buf);
            MemoryUtil.memFree(buf);
            return img;
        } catch (Exception e) {
            return 0;
        }
    }

    @Override
    public void drawImage(int imgId, float x, float y, float w, float h, float alpha) {
        if (vg == -1L || imgId <= 0 || w <= 0 || h <= 0) return;
        NanoVG.nvgImagePattern(vg, x, y, w, h, 0f, imgId, alpha, paint);
        NanoVG.nvgBeginPath(vg);
        NanoVG.nvgRect(vg, x, y, w, h);
        NanoVG.nvgFillPaint(vg, paint);
        NanoVG.nvgFill(vg);
    }
}
