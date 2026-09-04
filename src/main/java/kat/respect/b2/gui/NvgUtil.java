package kat.respect.b2.gui;

import kat.respect.b2.nanovg.NanoVGService;
import kat.respect.b2.render.Renderer2D;
import org.lwjgl.nanovg.NVGColor;
import org.lwjgl.nanovg.NVGPaint;
import org.lwjgl.nanovg.NanoVG;
import org.lwjgl.system.MemoryUtil;

import java.io.InputStream;
import java.nio.ByteBuffer;

/**
 * Universal 2D drawing facade for the ClickGUI.
 * Seamlessly routes drawing calls to NanoVG (OpenGL) or Blaze3D / Vulkan (Minecraft 26.2+ / Mobile).
 */
public final class NvgUtil {

    public static final int ALIGN_LEFT_TOP = NanoVG.NVG_ALIGN_LEFT | NanoVG.NVG_ALIGN_TOP;
    public static final int ALIGN_CENTER_TOP = NanoVG.NVG_ALIGN_CENTER | NanoVG.NVG_ALIGN_TOP;
    public static final int ALIGN_RIGHT_TOP = NanoVG.NVG_ALIGN_RIGHT | NanoVG.NVG_ALIGN_TOP;

    private static final float[] textBounds = new float[4];

    /** Reusable color object for the ARGB-int convenience overloads below. */
    private static final NVGColor SHARED = NVGColor.create();

    private NvgUtil() {}

    // --- Colors --------------------------------------------------------------

    public static void setColor(NVGColor c, int argb) {
        if (c == null) return;
        c.r(((argb >> 16) & 0xFF) / 255f);
        c.g(((argb >> 8) & 0xFF) / 255f);
        c.b((argb & 0xFF) / 255f);
        c.a(((argb >> 24) & 0xFF) / 255f);
    }

    public static void setColor(NVGColor c, int argb, float alphaMul) {
        if (c == null) return;
        float a = Math.max(0f, Math.min(1f, alphaMul));
        c.r(((argb >> 16) & 0xFF) / 255f * a);
        c.g(((argb >> 8) & 0xFF) / 255f * a);
        c.b((argb & 0xFF) / 255f * a);
        c.a(((argb >> 24) & 0xFF) / 255f * a);
    }

    public static void setColor(NVGColor c, float r, float g, float b, float a) {
        if (c == null) return;
        c.r(r);
        c.g(g);
        c.b(b);
        c.a(a);
    }

    public static int toArgb(NVGColor c) {
        if (c == null) return 0xFFFFFFFF;
        int a = Math.round(c.a() * 255f) & 0xFF;
        int r = Math.round(c.r() * 255f) & 0xFF;
        int g = Math.round(c.g() * 255f) & 0xFF;
        int b = Math.round(c.b() * 255f) & 0xFF;
        return (a << 24) | (r << 16) | (g << 8) | b;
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

    // --- State / Scissor ------------------------------------------------------

    public static void save(long vg) {
        if (Renderer2D.isNanoVGActive() && vg > 0) {
            NanoVG.nvgSave(vg);
        } else {
            Renderer2D.getBlaze3D().save();
        }
    }

    public static void restore(long vg) {
        if (Renderer2D.isNanoVGActive() && vg > 0) {
            NanoVG.nvgRestore(vg);
        } else {
            Renderer2D.getBlaze3D().restore();
        }
    }

    public static void intersectScissor(long vg, float x, float y, float w, float h) {
        if (Renderer2D.isNanoVGActive() && vg > 0) {
            NanoVG.nvgIntersectScissor(vg, x, y, w, h);
        } else {
            Renderer2D.getBlaze3D().pushScissor(x, y, w, h);
        }
    }

    public static void scissor(long vg, float x, float y, float w, float h) {
        intersectScissor(vg, x, y, w, h);
    }

    public static void resetScissor(long vg) {
        if (Renderer2D.isNanoVGActive() && vg > 0) {
            NanoVG.nvgResetScissor(vg);
        } else {
            Renderer2D.getBlaze3D().popScissor();
        }
    }

    // --- Shapes ----------------------------------------------------------------

    // ARGB-int convenience overloads (no NVGColor juggling needed by callers).
    // Note: SHARED is mutated per call — do not stash the color between calls.

    public static void fillRect(long vg, float x, float y, float w, float h, int argb) {
        setColor(SHARED, argb);
        fillRect(vg, SHARED, x, y, w, h);
    }

    public static void fillRounded(long vg, float x, float y, float w, float h, float r, int argb) {
        setColor(SHARED, argb);
        fillRounded(vg, SHARED, x, y, w, h, r);
    }

    public static void strokeRect(long vg, float x, float y, float w, float h, float lineW, int argb) {
        setColor(SHARED, argb);
        strokeRect(vg, SHARED, x, y, w, h, lineW);
    }

    public static void strokeRounded(long vg, float x, float y, float w, float h, float r, float lineW, int argb) {
        setColor(SHARED, argb);
        strokeRounded(vg, SHARED, x, y, w, h, r, lineW);
    }

    public static void fillCircle(long vg, float cx, float cy, float r, int argb) {
        setColor(SHARED, argb);
        fillCircle(vg, SHARED, cx, cy, r);
    }

    public static void drawText(long vg, String text, float x, float y, float size, int argb, int align) {
        setColor(SHARED, argb);
        drawText(vg, SHARED, text, x, y, size, align);
    }

    public static void fillRect(long vg, NVGColor c, float x, float y, float w, float h) {
        if (w <= 0 || h <= 0) return;
        if (Renderer2D.isNanoVGActive() && vg > 0) {
            NanoVG.nvgBeginPath(vg);
            NanoVG.nvgRect(vg, x, y, w, h);
            NanoVG.nvgFillColor(vg, c);
            NanoVG.nvgFill(vg);
        } else {
            Renderer2D.getBlaze3D().fillRect(x, y, w, h, toArgb(c));
        }
    }

    public static void fillRounded(long vg, NVGColor c, float x, float y, float w, float h, float r) {
        if (w <= 0 || h <= 0) return;
        if (Renderer2D.isNanoVGActive() && vg > 0) {
            NanoVG.nvgBeginPath(vg);
            if (r > 0f) {
                NanoVG.nvgRoundedRect(vg, x, y, w, h, r);
            } else {
                NanoVG.nvgRect(vg, x, y, w, h);
            }
            NanoVG.nvgFillColor(vg, c);
            NanoVG.nvgFill(vg);
        } else {
            Renderer2D.getBlaze3D().fillRounded(x, y, w, h, r, toArgb(c));
        }
    }

    public static void strokeRect(long vg, NVGColor c, float x, float y, float w, float h, float lineW) {
        if (w <= 0 || h <= 0) return;
        if (Renderer2D.isNanoVGActive() && vg > 0) {
            NanoVG.nvgBeginPath(vg);
            NanoVG.nvgRect(vg, x, y, w, h);
            NanoVG.nvgStrokeColor(vg, c);
            NanoVG.nvgStrokeWidth(vg, lineW);
            NanoVG.nvgStroke(vg);
        } else {
            Renderer2D.getBlaze3D().strokeRect(x, y, w, h, lineW, toArgb(c));
        }
    }

    public static void strokeRounded(long vg, NVGColor c, float x, float y, float w, float h, float r, float lineW) {
        if (w <= 0 || h <= 0) return;
        if (Renderer2D.isNanoVGActive() && vg > 0) {
            NanoVG.nvgBeginPath(vg);
            if (r > 0f) {
                NanoVG.nvgRoundedRect(vg, x, y, w, h, r);
            } else {
                NanoVG.nvgRect(vg, x, y, w, h);
            }
            NanoVG.nvgStrokeColor(vg, c);
            NanoVG.nvgStrokeWidth(vg, lineW);
            NanoVG.nvgStroke(vg);
        } else {
            Renderer2D.getBlaze3D().strokeRounded(x, y, w, h, r, lineW, toArgb(c));
        }
    }

    public static void fillRoundedTop(long vg, NVGColor c, float x, float y, float w, float h, float r) {
        if (w <= 0 || h <= 0) return;
        if (Renderer2D.isNanoVGActive() && vg > 0) {
            NanoVG.nvgBeginPath(vg);
            if (r > 0f) {
                NanoVG.nvgRoundedRectVarying(vg, x, y, w, h, r, r, 0f, 0f);
            } else {
                NanoVG.nvgRect(vg, x, y, w, h);
            }
            NanoVG.nvgFillColor(vg, c);
            NanoVG.nvgFill(vg);
        } else {
            Renderer2D.getBlaze3D().fillRoundedTop(x, y, w, h, r, toArgb(c));
        }
    }

    public static void fillRoundedTop(long vg, float x, float y, float w, float h, float r, int argb) {
        setColor(SHARED, argb);
        fillRoundedTop(vg, SHARED, x, y, w, h, r);
    }

    public static void fillRoundedBottom(long vg, NVGColor c, float x, float y, float w, float h, float r) {
        if (w <= 0 || h <= 0) return;
        if (Renderer2D.isNanoVGActive() && vg > 0) {
            NanoVG.nvgBeginPath(vg);
            if (r > 0f) {
                NanoVG.nvgRoundedRectVarying(vg, x, y, w, h, 0f, 0f, r, r);
            } else {
                NanoVG.nvgRect(vg, x, y, w, h);
            }
            NanoVG.nvgFillColor(vg, c);
            NanoVG.nvgFill(vg);
        } else {
            Renderer2D.getBlaze3D().fillRoundedVarying(x, y, w, h, 0f, 0f, r, r, toArgb(c));
        }
    }

    public static void fillRoundedBottom(long vg, float x, float y, float w, float h, float r, int argb) {
        setColor(SHARED, argb);
        fillRoundedBottom(vg, SHARED, x, y, w, h, r);
    }

    public static void fillRoundedVarying(long vg, NVGColor c, float x, float y, float w, float h, float tl, float tr, float br, float bl) {
        if (w <= 0 || h <= 0) return;
        if (Renderer2D.isNanoVGActive() && vg > 0) {
            NanoVG.nvgBeginPath(vg);
            NanoVG.nvgRoundedRectVarying(vg, x, y, w, h, tl, tr, br, bl);
            NanoVG.nvgFillColor(vg, c);
            NanoVG.nvgFill(vg);
        } else {
            Renderer2D.getBlaze3D().fillRoundedVarying(x, y, w, h, tl, tr, br, bl, toArgb(c));
        }
    }

    public static void fillCircle(long vg, NVGColor c, float cx, float cy, float r) {
        if (r <= 0) return;
        if (Renderer2D.isNanoVGActive() && vg > 0) {
            NanoVG.nvgBeginPath(vg);
            NanoVG.nvgCircle(vg, cx, cy, r);
            NanoVG.nvgFillColor(vg, c);
            NanoVG.nvgFill(vg);
        } else {
            Renderer2D.getBlaze3D().fillCircle(cx, cy, r, toArgb(c));
        }
    }

    public static void strokeCircle(long vg, NVGColor c, float cx, float cy, float r, float lineW) {
        if (r <= 0) return;
        if (Renderer2D.isNanoVGActive() && vg > 0) {
            NanoVG.nvgBeginPath(vg);
            NanoVG.nvgCircle(vg, cx, cy, r);
            NanoVG.nvgStrokeColor(vg, c);
            NanoVG.nvgStrokeWidth(vg, lineW);
            NanoVG.nvgStroke(vg);
        } else {
            Renderer2D.getBlaze3D().strokeRounded(cx - r, cy - r, r * 2, r * 2, r, lineW, toArgb(c));
        }
    }

    public static void strokeCircle(long vg, float cx, float cy, float r, float lineW, int argb) {
        setColor(SHARED, argb);
        strokeCircle(vg, SHARED, cx, cy, r, lineW);
    }

    public static void drawLine(long vg, NVGColor c, float x1, float y1, float x2, float y2, float lineW) {
        if (Renderer2D.isNanoVGActive() && vg > 0) {
            NanoVG.nvgBeginPath(vg);
            NanoVG.nvgMoveTo(vg, x1, y1);
            NanoVG.nvgLineTo(vg, x2, y2);
            NanoVG.nvgStrokeColor(vg, c);
            NanoVG.nvgStrokeWidth(vg, lineW);
            NanoVG.nvgStroke(vg);
        } else {
            float dx = x2 - x1;
            float dy = y2 - y1;
            float len = (float) Math.hypot(dx, dy);
            if (len > 0) {
                float minX = Math.min(x1, x2);
                float minY = Math.min(y1, y2);
                float w = Math.max(Math.abs(dx), lineW);
                float h = Math.max(Math.abs(dy), lineW);
                Renderer2D.getBlaze3D().fillRect(minX, minY, w, h, toArgb(c));
            }
        }
    }

    public static void drawLine(long vg, float x1, float y1, float x2, float y2, float lineW, int argb) {
        setColor(SHARED, argb);
        drawLine(vg, SHARED, x1, y1, x2, y2, lineW);
    }

    /** Linear blend between two packed ARGB colors (t 0..1). */
    public static int lerpColor(int a, int b, float t) {
        t = Math.max(0f, Math.min(1f, t));
        int ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF, aa = (a >> 24) & 0xFF;
        int br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF, ba = (b >> 24) & 0xFF;
        return (((int) (aa + (ba - aa) * t)) << 24)
                | (((int) (ar + (br - ar) * t)) << 16)
                | (((int) (ag + (bg - ag) * t)) << 8)
                | ((int) (ab + (bb - ab) * t));
    }

    public static void fillGradient(long vg, NVGPaint paint, NVGColor c1, NVGColor c2,
                                    float x, float y, float w, float h, boolean vertical) {
        fillGradient(vg, paint, c1, c2, x, y, w, h, 0f, vertical);
    }

    public static void fillGradient(long vg, NVGPaint paint, NVGColor c1, NVGColor c2,
                                    float x, float y, float w, float h, float r, boolean vertical) {
        if (w <= 0 || h <= 0) return;
        if (Renderer2D.isNanoVGActive() && vg > 0) {
            NanoVG.nvgLinearGradient(vg,
                    x, y,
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
        } else {
            Renderer2D.getBlaze3D().fillGradient(x, y, w, h, r, toArgb(c1), toArgb(c2), vertical);
        }
    }

    /**
     * Drop shadow for sharp/rectangular panels.
     * Each ring is an offset copy of the shape. For the rings to stay
     * concentric with the base shape, the corner radius must grow by the
     * same amount as the rect expands — otherwise the glow visibly pulls
     * inwards at the rounded corners.
     */
    public static void drawShadow(long vg, NVGColor c, float x, float y, float w, float h, float radius, int shadowArgb) {
        if (w <= 0 || h <= 0) return;
        if (Renderer2D.isNanoVGActive() && vg > 0) {
            float[] layers = { 4f, 3f, 2f, 1f };
            int[] alphas = { 6, 12, 20, 30 };
            for (int i = 0; i < layers.length; i++) {
                float spread = layers[i];
                setColor(c, shadowArgb, alphas[i] / 255f);
                if (radius > 0) {
                    fillRounded(vg, c, x - spread, y - spread, w + spread * 2, h + spread * 2, radius + spread);
                } else {
                    fillRect(vg, c, x - spread, y - spread, w + spread * 2, h + spread * 2);
                }
            }
        } else {
            Renderer2D.getBlaze3D().drawShadow(x, y, w, h, radius, shadowArgb);
        }
    }

    // --- Text -------------------------------------------------------------------

    public static void drawText(long vg, NVGColor c, String text, float x, float y, float size, int align) {
        if (text == null || text.isEmpty()) return;
        if (Renderer2D.isNanoVGActive() && vg > 0) {
            NanoVG.nvgFontFace(vg, NanoVGService.FONT_NAME);
            NanoVG.nvgFontSize(vg, size);
            NanoVG.nvgTextAlign(vg, align);
            NanoVG.nvgFillColor(vg, c);
            NanoVG.nvgText(vg, x, y, text);
        } else {
            Renderer2D.getBlaze3D().drawText(text, x, y, size, toArgb(c), align);
        }
    }

    /**
     * Draws text with a soft shadow (draws a translucent copy offset down-right first).
     */
    public static void drawTextShadow(long vg, NVGColor c, NVGColor shadowC, String text, float x, float y, float size, int align) {
        if (text == null || text.isEmpty()) return;
        if (Renderer2D.isNanoVGActive() && vg > 0) {
            NanoVG.nvgFontFace(vg, NanoVGService.FONT_NAME);
            NanoVG.nvgFontSize(vg, size);
            NanoVG.nvgTextAlign(vg, align);
            NanoVG.nvgFillColor(vg, shadowC);
            NanoVG.nvgText(vg, x + 1f, y + 1f, text);
            NanoVG.nvgFillColor(vg, c);
            NanoVG.nvgText(vg, x, y, text);
        } else {
            Renderer2D.getBlaze3D().drawTextShadow(text, x, y, size, toArgb(c), toArgb(shadowC), align);
        }
    }

    public static float textWidth(long vg, String text, float size) {
        if (text == null || text.isEmpty()) return 0f;
        if (Renderer2D.isNanoVGActive() && vg > 0) {
            NanoVG.nvgFontFace(vg, NanoVGService.FONT_NAME);
            NanoVG.nvgFontSize(vg, size);
            NanoVG.nvgTextBounds(vg, 0, 0, text, textBounds);
            return textBounds[2] - textBounds[0];
        } else {
            return Renderer2D.getBlaze3D().textWidth(text, size);
        }
    }

    // --- Chevrons -----------------------------------------------------------------

    public static void drawChevronDown(long vg, NVGColor c, float cx, float cy, float size) {
        if (Renderer2D.isNanoVGActive() && vg > 0) {
            NanoVG.nvgBeginPath(vg);
            NanoVG.nvgMoveTo(vg, cx - size, cy - size * 0.55f);
            NanoVG.nvgLineTo(vg, cx + size, cy - size * 0.55f);
            NanoVG.nvgLineTo(vg, cx, cy + size * 0.55f);
            NanoVG.nvgClosePath(vg);
            NanoVG.nvgFillColor(vg, c);
            NanoVG.nvgFill(vg);
        } else {
            Renderer2D.getBlaze3D().drawChevronDown(cx, cy, size, toArgb(c));
        }
    }

    public static void drawChevronRight(long vg, NVGColor c, float cx, float cy, float size) {
        if (Renderer2D.isNanoVGActive() && vg > 0) {
            NanoVG.nvgBeginPath(vg);
            NanoVG.nvgMoveTo(vg, cx - size * 0.55f, cy - size);
            NanoVG.nvgLineTo(vg, cx - size * 0.55f, cy + size);
            NanoVG.nvgLineTo(vg, cx + size * 0.55f, cy);
            NanoVG.nvgClosePath(vg);
            NanoVG.nvgFillColor(vg, c);
            NanoVG.nvgFill(vg);
        } else {
            Renderer2D.getBlaze3D().drawChevronRight(cx, cy, size, toArgb(c));
        }
    }

    // --- Images / Textures --------------------------------------------------------

    public static int loadTexture(long vg, String resourcePath) {
        try (var is = NvgUtil.class.getResourceAsStream(resourcePath)) {
            if (is == null) return 0;
            byte[] bytes = is.readAllBytes();
            ByteBuffer buf = MemoryUtil.memAlloc(bytes.length);
            buf.put(bytes);
            buf.flip();
            int img = (Renderer2D.isNanoVGActive() && vg > 0) ? NanoVG.nvgCreateImageMem(vg, 0, buf) : 0;
            MemoryUtil.memFree(buf);
            return img;
        } catch (Exception e) {
            return 0;
        }
    }

    public static void drawImage(long vg, NVGPaint paint, int imgId, float x, float y, float w, float h, float alpha) {
        if (imgId <= 0 || w <= 0 || h <= 0) return;
        if (Renderer2D.isNanoVGActive() && vg > 0) {
            NanoVG.nvgImagePattern(vg, x, y, w, h, 0f, imgId, alpha, paint);
            NanoVG.nvgBeginPath(vg);
            NanoVG.nvgRect(vg, x, y, w, h);
            NanoVG.nvgFillPaint(vg, paint);
            NanoVG.nvgFill(vg);
        } else {
            Renderer2D.getBlaze3D().drawImage(imgId, x, y, w, h, alpha);
        }
    }
}
