package kat.respect.b2.gui;

import kat.respect.b2.nanovg.NativeNvg;
import kat.respect.b2.nanovg.NanoVGService;
import org.lwjgl.nanovg.NVGColor;
import org.lwjgl.nanovg.NVGPaint;
import org.lwjgl.nanovg.NanoVG;

/**
 * NanoVG drawing helpers for the ClickGUI. All coordinates are in GUI-scaled
 * user units; colors are packed ARGB ints (like the vanilla rendering used).
 *
 * Every primitive dispatches to {@link NativeNvg} when it is active
 * (VulkanMod replaces OpenGL, so NanoVG's GL backend cannot run) — the rest
 * of the GUI code is identical in both modes.
 */
public final class NvgUtil {

    public static final int ALIGN_LEFT_TOP = NanoVG.NVG_ALIGN_LEFT | NanoVG.NVG_ALIGN_TOP;
    public static final int ALIGN_CENTER_TOP = NanoVG.NVG_ALIGN_CENTER | NanoVG.NVG_ALIGN_TOP;
    public static final int ALIGN_RIGHT_TOP = NanoVG.NVG_ALIGN_RIGHT | NanoVG.NVG_ALIGN_TOP;

    private NvgUtil() {}

    // --- Colors --------------------------------------------------------------

    public static void setColor(NVGColor c, int argb) {
        c.r(((argb >> 16) & 0xFF) / 255f);
        c.g(((argb >> 8) & 0xFF) / 255f);
        c.b((argb & 0xFF) / 255f);
        c.a(((argb >> 24) & 0xFF) / 255f);
    }

    public static void setColor(NVGColor c, int argb, float alphaMul) {
        float a = Math.max(0f, Math.min(1f, alphaMul));
        c.r(((argb >> 16) & 0xFF) / 255f * a);
        c.g(((argb >> 8) & 0xFF) / 255f * a);
        c.b((argb & 0xFF) / 255f * a);
        c.a(((argb >> 24) & 0xFF) / 255f * a);
    }

    public static void setColor(NVGColor c, float r, float g, float b, float a) {
        c.r(r);
        c.g(g);
        c.b(b);
        c.a(a);
    }

    public static int withAlpha(int argb, int alpha) {
        return (alpha << 24) | (argb & 0x00FFFFFF);
    }

    public static int brighten(int argb, float amount) {
        int r = (argb >> 16) & 0xFF;
        int g = (argb >> 8) & 0xFF;
        int b = argb & 0xFF;
        r = Math.min(255, (int) (r + (255 - r) * amount));
        g = Math.min(255, (int) (g + (255 - g) * amount));
        b = Math.min(255, (int) (b + (255 - b) * amount));
        return ((argb >> 24) & 0xFF) << 24 | (r << 16) | (g << 8) | b;
    }

    public static int darken(int argb, float amount) {
        int r = (argb >> 16) & 0xFF;
        int g = (argb >> 8) & 0xFF;
        int b = argb & 0xFF;
        r = Math.max(0, (int) (r * (1f - amount)));
        g = Math.max(0, (int) (g * (1f - amount)));
        b = Math.max(0, (int) (b * (1f - amount)));
        return ((argb >> 24) & 0xFF) << 24 | (r << 16) | (g << 8) | b;
    }

    // --- Shapes ----------------------------------------------------------------

    public static void fillRect(long vg, NVGColor c, float x, float y, float w, float h) {
        if (w <= 0 || h <= 0) return;
        if (NativeNvg.active()) {
            NativeNvg.fillRect(c, x, y, w, h);
            return;
        }
        NanoVG.nvgBeginPath(vg);
        NanoVG.nvgRect(vg, x, y, w, h);
        NanoVG.nvgFillColor(vg, c);
        NanoVG.nvgFill(vg);
    }

    public static void fillRounded(long vg, NVGColor c, float x, float y, float w, float h, float r) {
        if (w <= 0 || h <= 0) return;
        if (NativeNvg.active()) {
            NativeNvg.fillRounded(c, x, y, w, h, r);
            return;
        }
        NanoVG.nvgBeginPath(vg);
        NanoVG.nvgRoundedRect(vg, x, y, w, h, r);
        NanoVG.nvgFillColor(vg, c);
        NanoVG.nvgFill(vg);
    }

    public static void strokeRect(long vg, NVGColor c, float x, float y, float w, float h, float lineW) {
        if (w <= 0 || h <= 0) return;
        if (NativeNvg.active()) {
            NativeNvg.strokeRect(c, x, y, w, h, lineW);
            return;
        }
        NanoVG.nvgBeginPath(vg);
        NanoVG.nvgRect(vg, x, y, w, h);
        NanoVG.nvgStrokeColor(vg, c);
        NanoVG.nvgStrokeWidth(vg, lineW);
        NanoVG.nvgStroke(vg);
    }

    public static void fillGradient(long vg, NVGPaint paint, NVGColor c1, NVGColor c2,
                                    float x, float y, float w, float h, boolean vertical) {
        fillGradient(vg, paint, c1, c2, x, y, w, h, 0f, vertical);
    }

    public static void fillGradient(long vg, NVGPaint paint, NVGColor c1, NVGColor c2,
                                    float x, float y, float w, float h, float r, boolean vertical) {
        if (NativeNvg.active()) {
            NativeNvg.fillGradient(c1, c2, x, y, w, h, r, vertical);
            return;
        }
        NanoVG.nvgLinearGradient(vg,
                vertical ? x : x, vertical ? y : y,
                vertical ? x : x + w, vertical ? y + h : y,
                c1, c2, paint);
        NanoVG.nvgBeginPath(vg);
        if (r > 0) {
            NanoVG.nvgRoundedRect(vg, x, y, w, h, r);
        } else {
            NanoVG.nvgRect(vg, x, y, w, h);
        }
        NanoVG.nvgFillPaint(vg, paint);
        NanoVG.nvgFill(vg);
    }

    /**
     * Drop shadow for sharp/rectangular panels.
     */
    public static void drawShadow(long vg, NVGColor c, float x, float y, float w, float h, float radius, int shadowArgb) {
        float[] layers = { 4f, 3f, 2f, 1f };
        int[] alphas = { 6, 12, 20, 30 };
        for (int i = 0; i < layers.length; i++) {
            setColor(c, shadowArgb, alphas[i] / 255f);
            if (radius > 0) {
                if (NativeNvg.active()) {
                    NativeNvg.fillRounded(c, x - layers[i], y - layers[i], w + layers[i] * 2, h + layers[i] * 2, radius + layers[i] * 0.6f);
                } else {
                    fillRounded(vg, c, x - layers[i], y - layers[i], w + layers[i] * 2, h + layers[i] * 2, radius + layers[i] * 0.6f);
                }
            } else {
                if (NativeNvg.active()) {
                    NativeNvg.fillRect(c, x - layers[i], y - layers[i], w + layers[i] * 2, h + layers[i] * 2);
                } else {
                    fillRect(vg, c, x - layers[i], y - layers[i], w + layers[i] * 2, h + layers[i] * 2);
                }
            }
        }
    }

    // --- Text -------------------------------------------------------------------

    public static void drawText(long vg, NVGColor c, String text, float x, float y, float size, int align) {
        if (NativeNvg.active()) {
            NativeNvg.drawText(c, text, x, y, size, align);
            return;
        }
        NanoVG.nvgFontFace(vg, NanoVGService.FONT_NAME);
        NanoVG.nvgFontSize(vg, size);
        NanoVG.nvgTextAlign(vg, align);
        NanoVG.nvgFillColor(vg, c);
        NanoVG.nvgText(vg, x, y, text);
    }

    /**
     * Draws text with a soft shadow (draws a translucent copy offset down-right first).
     */
    public static void drawTextShadow(long vg, NVGColor c, NVGColor shadowC, String text, float x, float y, float size, int align) {
        if (NativeNvg.active()) {
            NativeNvg.drawTextShadow(c, shadowC, text, x, y, size, align);
            return;
        }
        NanoVG.nvgFontFace(vg, NanoVGService.FONT_NAME);
        NanoVG.nvgFontSize(vg, size);
        NanoVG.nvgTextAlign(vg, align);
        NanoVG.nvgFillColor(vg, shadowC);
        NanoVG.nvgText(vg, x + 1f, y + 1f, text);
        NanoVG.nvgFillColor(vg, c);
        NanoVG.nvgText(vg, x, y, text);
    }

    public static float textWidth(long vg, String text, float size) {
        if (NativeNvg.active()) {
            return NativeNvg.textWidth(text, size);
        }
        NanoVG.nvgFontFace(vg, NanoVGService.FONT_NAME);
        NanoVG.nvgFontSize(vg, size);
        float[] bounds = new float[4];
        NanoVG.nvgTextBounds(vg, 0, 0, text, bounds);
        return bounds[2] - bounds[0];
    }

    // --- Chevrons -----------------------------------------------------------------

    public static void drawChevronDown(long vg, NVGColor c, float cx, float cy, float size) {
        if (NativeNvg.active()) {
            NativeNvg.drawChevronDown(c, cx, cy, size);
            return;
        }
        NanoVG.nvgBeginPath(vg);
        NanoVG.nvgMoveTo(vg, cx - size, cy - size * 0.55f);
        NanoVG.nvgLineTo(vg, cx + size, cy - size * 0.55f);
        NanoVG.nvgLineTo(vg, cx, cy + size * 0.55f);
        NanoVG.nvgClosePath(vg);
        NanoVG.nvgFillColor(vg, c);
        NanoVG.nvgFill(vg);
    }

    public static void drawChevronRight(long vg, NVGColor c, float cx, float cy, float size) {
        if (NativeNvg.active()) {
            NativeNvg.drawChevronRight(c, cx, cy, size);
            return;
        }
        NanoVG.nvgBeginPath(vg);
        NanoVG.nvgMoveTo(vg, cx - size * 0.55f, cy - size);
        NanoVG.nvgLineTo(vg, cx - size * 0.55f, cy + size);
        NanoVG.nvgLineTo(vg, cx + size * 0.55f, cy);
        NanoVG.nvgClosePath(vg);
        NanoVG.nvgFillColor(vg, c);
        NanoVG.nvgFill(vg);
    }

    // --- Scissor clipping (used by panels/components to clip scroll regions) -----

    public static void save(long vg) {
        if (NativeNvg.active()) {
            NativeNvg.save();
            return;
        }
        NanoVG.nvgSave(vg);
    }

    public static void intersectScissor(long vg, float x, float y, float w, float h) {
        if (NativeNvg.active()) {
            NativeNvg.intersectScissor(x, y, w, h);
            return;
        }
        NanoVG.nvgIntersectScissor(vg, x, y, w, h);
    }

    public static void restore(long vg) {
        if (NativeNvg.active()) {
            NativeNvg.restore();
            return;
        }
        NanoVG.nvgRestore(vg);
    }

    // --- Images / Textures --------------------------------------------------------

    public static int loadTexture(long vg, String resourcePath) {
        if (NativeNvg.active()) {
            return NativeNvg.loadTexture(resourcePath);
        }
        try (var is = NvgUtil.class.getResourceAsStream(resourcePath)) {
            if (is == null) return 0;
            byte[] bytes = is.readAllBytes();
            java.nio.ByteBuffer buf = org.lwjgl.system.MemoryUtil.memAlloc(bytes.length);
            buf.put(bytes);
            buf.flip();
            int img = NanoVG.nvgCreateImageMem(vg, 0, buf);
            org.lwjgl.system.MemoryUtil.memFree(buf);
            return img;
        } catch (Exception e) {
            return 0;
        }
    }

    public static void drawImage(long vg, NVGPaint paint, int imgId, float x, float y, float w, float h, float alpha) {
        if (imgId <= 0 || w <= 0 || h <= 0) return;
        if (NativeNvg.active()) {
            NativeNvg.drawImage(imgId, x, y, w, h, alpha);
            return;
        }
        NanoVG.nvgImagePattern(vg, x, y, w, h, 0f, imgId, alpha, paint);
        NanoVG.nvgBeginPath(vg);
        NanoVG.nvgRect(vg, x, y, w, h);
        NanoVG.nvgFillPaint(vg, paint);
        NanoVG.nvgFill(vg);
    }
}
