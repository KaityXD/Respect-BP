package kat.respect.b2.nanovg;

import kat.respect.b2.gui.RenderUtil;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.lwjgl.nanovg.NVGColor;
import org.lwjgl.nanovg.NanoVG;

/**
 * VulkanMod-compatible fallback backend for the ClickGUI.
 *
 * VulkanMod replaces Minecraft's OpenGL pipeline entirely — there is no GL
 * context and no GLCapabilities, so the NanoVG (GL) backend throws
 * "No GLCapabilities instance has been set" on its very first call. This
 * backend implements the same draw primitives the GUI uses (dispatched from
 * {@link NvgUtil}) on top of the vanilla {@link GuiGraphicsExtractor}, which
 * VulkanMod does implement. No GL is ever touched here.
 *
 * The GUI draws in unscaled "user units"; the frame entry applies an overall
 * scale and an open-animation global alpha (NanoVG's nvgScale/nvgGlobalAlpha).
 * This class reproduces both by transforming coordinates/colors internally,
 * so panels/components render unchanged in both modes.
 */
public final class NativeNvg {

    /** Detected once at class load — VulkanMod's mod id is "vulkanmod". */
    private static final boolean ACTIVE = FabricLoader.getInstance().isModLoaded("vulkanmod");

    private static final ThreadLocal<GuiGraphicsExtractor> CTX = new ThreadLocal<>();

    private static float scale = 1f;
    private static float alpha = 1f;

    // Scissor stack for NvgUtil.save()/intersectScissor()/restore().
    // Depth is tiny (panel list + color picker) — fixed arrays, zero allocation.
    private static final int MAX_SCISSORS = 8;
    private static final int[] SCISSOR_X1 = new int[MAX_SCISSORS];
    private static final int[] SCISSOR_Y1 = new int[MAX_SCISSORS];
    private static final int[] SCISSOR_X2 = new int[MAX_SCISSORS];
    private static final int[] SCISSOR_Y2 = new int[MAX_SCISSORS];
    private static final boolean[] SCISSOR_ON = new boolean[MAX_SCISSORS];
    private static int scissorDepth = 0;
    private static int curX1, curY1, curX2, curY2;
    private static boolean curScissor = false;

    private NativeNvg() {}

    // --- Frame entry ---------------------------------------------------------

    public static boolean active() {
        return ACTIVE;
    }

    public static void beginFrame(GuiGraphicsExtractor graphics, float frameScale, float frameAlpha) {
        CTX.set(graphics);
        scale = frameScale;
        alpha = frameAlpha;
        scissorDepth = 0;
        curScissor = false;
        graphics.disableScissor();
    }

    public static void endFrame() {
        CTX.remove();
        scale = 1f;
        alpha = 1f;
    }

    // --- Helpers ---------------------------------------------------------------

    private static GuiGraphicsExtractor g() {
        return CTX.get();
    }

    private static int tx(float x) {
        return Math.round(x * scale);
    }

    private static int ty(float y) {
        return Math.round(y * scale);
    }

    private static int applyAlpha(int argb) {
        if (alpha >= 1f) return argb;
        int a = Math.round(((argb >>> 24) & 0xFF) * alpha);
        return (a << 24) | (argb & 0x00FFFFFF);
    }

    private static int color(NVGColor c) {
        int r = Math.round(c.r() * 255f);
        int g = Math.round(c.g() * 255f);
        int b = Math.round(c.b() * 255f);
        int a = Math.round(c.a() * 255f);
        return applyAlpha((a << 24) | (r << 16) | (g << 8) | b);
    }

    // --- Shapes ----------------------------------------------------------------

    public static void fillRect(NVGColor c, float x, float y, float w, float h) {
        if (w <= 0 || h <= 0) return;
        GuiGraphicsExtractor gg = g();
        gg.fill(tx(x), ty(y), tx(x + w), ty(y + h), color(c));
    }

    public static void fillRounded(NVGColor c, float x, float y, float w, float h, float r) {
        if (w <= 0 || h <= 0) return;
        RenderUtil.fillRounded(g(), tx(x), ty(y), Math.round(w * scale), Math.round(h * scale),
                Math.round(r * scale), color(c));
    }

    public static void strokeRect(NVGColor c, float x, float y, float w, float h, float lineW) {
        if (w <= 0 || h <= 0) return;
        GuiGraphicsExtractor gg = g();
        int x0 = tx(x), y0 = ty(y), x1 = tx(x + w), y1 = ty(y + h);
        int lw = Math.max(1, Math.round(lineW * scale));
        int col = color(c);
        gg.fill(x0, y0, x1, y0 + lw, col); // top
        gg.fill(x0, y1 - lw, x1, y1, col); // bottom
        gg.fill(x0, y0, x0 + lw, y1, col); // left
        gg.fill(x1 - lw, y0, x1, y1, col); // right
    }

    public static void fillGradient(NVGColor c1, NVGColor c2, float x, float y, float w, float h, boolean vertical) {
        fillGradient(c1, c2, x, y, w, h, 0f, vertical);
    }

    public static void fillGradient(NVGColor c1, NVGColor c2, float x, float y, float w, float h,
                                    float r, boolean vertical) {
        if (w <= 0 || h <= 0) return;
        int x0 = tx(x), y0 = ty(y), x1 = tx(x + w), y1 = ty(y + h);
        int cTop = color(c1), cBottom = color(c2);
        if (vertical) {
            g().fillGradient(x0, y0, x1, y1, cTop, cBottom);
        } else {
            RenderUtil.fillGradientHorizontal(g(), x0, y0, x1 - x0, y1 - y0, cTop, cBottom);
        }
    }

    public static void drawShadow(NVGColor c, float x, float y, float w, float h, float radius, int shadowArgb) {
        RenderUtil.drawShadow(g(), tx(x), ty(y), Math.round(w * scale), Math.round(h * scale),
                Math.round(radius * scale), applyAlpha(shadowArgb));
    }

    // --- Text -------------------------------------------------------------------

    public static void drawText(NVGColor c, String text, float x, float y, float size, int align) {
        Font font = Minecraft.getInstance().font;
        int x0 = tx(x);
        if ((align & NanoVG.NVG_ALIGN_CENTER) != 0) {
            x0 -= font.width(text) / 2;
        } else if ((align & NanoVG.NVG_ALIGN_RIGHT) != 0) {
            x0 -= font.width(text);
        }
        g().text(font, text, x0, ty(y), color(c), false);
    }

    public static void drawTextShadow(NVGColor c, NVGColor shadowC, String text, float x, float y, float size, int align) {
        drawText(shadowC, text, x + 1f, y + 1f, size, align);
        drawText(c, text, x, y, size, align);
    }

    public static float textWidth(String text, float size) {
        return Minecraft.getInstance().font.width(text);
    }

    // --- Chevrons (triangles via scanline) ---------------------------------------

    public static void drawChevronDown(NVGColor c, float cx, float cy, float size) {
        fillTriangle(g(), color(c),
                cx - size, cy - size * 0.55f,
                cx + size, cy - size * 0.55f,
                cx, cy + size * 0.55f);
    }

    public static void drawChevronRight(NVGColor c, float cx, float cy, float size) {
        fillTriangle(g(), color(c),
                cx - size * 0.55f, cy - size,
                cx - size * 0.55f, cy + size,
                cx + size * 0.55f, cy);
    }

    private static void fillTriangle(GuiGraphicsExtractor gg, int argb, float x1, float y1,
                                     float x2, float y2, float x3, float y3) {
        float s = scale;
        x1 *= s; y1 *= s;
        x2 *= s; y2 *= s;
        x3 *= s; y3 *= s;

        // Sort vertices by y ascending (v1 top, v3 bottom).
        if (y1 > y2) { float t = x1; x1 = x2; x2 = t; t = y1; y1 = y2; y2 = t; }
        if (y1 > y3) { float t = x1; x1 = x3; x3 = t; t = y1; y1 = y3; y3 = t; }
        if (y2 > y3) { float t = x2; x2 = x3; x3 = t; t = y2; y2 = y3; y3 = t; }

        int yStart = (int) Math.ceil(y1);
        int yEnd = (int) Math.floor(y3);
        for (int y = yStart; y <= yEnd; y++) {
            float yf = y + 0.5f;
            float xa = edgeX(x1, y1, x2, y2, yf, x2);
            float xb = edgeX(x1, y1, x3, y3, yf, x3);
            if (yf >= y2) {
                xa = edgeX(x2, y2, x3, y3, yf, x3);
            }
            int l = (int) Math.floor(Math.min(xa, xb));
            int r = (int) Math.ceil(Math.max(xa, xb));
            if (r > l) gg.fill(l, y, r, y + 1, argb);
        }
    }

    /** X at scanline y along edge (p1 -> p2); xFallback for degenerate vertical edges. */
    private static float edgeX(float x1, float y1, float x2, float y2, float y, float xFallback) {
        if (y2 == y1) return xFallback;
        return x1 + (x2 - x1) * (y - y1) / (y2 - y1);
    }

    // --- Scissor (NvgUtil.save/intersectScissor/restore) ---------------------------

    public static void save() {
        if (scissorDepth >= MAX_SCISSORS - 1) return;
        SCISSOR_X1[scissorDepth] = curX1;
        SCISSOR_Y1[scissorDepth] = curY1;
        SCISSOR_X2[scissorDepth] = curX2;
        SCISSOR_Y2[scissorDepth] = curY2;
        SCISSOR_ON[scissorDepth] = curScissor;
        scissorDepth++;
    }

    public static void intersectScissor(float x, float y, float w, float h) {
        int x1 = tx(x), y1 = ty(y), x2 = tx(x + w), y2 = ty(y + h);
        if (curScissor) {
            x1 = Math.max(x1, curX1);
            y1 = Math.max(y1, curY1);
            x2 = Math.min(x2, curX2);
            y2 = Math.min(y2, curY2);
        }
        curX1 = x1;
        curY1 = y1;
        curX2 = x2;
        curY2 = y2;
        curScissor = true;
        GuiGraphicsExtractor gg = g();
        if (x2 > x1 && y2 > y1) {
            gg.enableScissor(x1, y1, x2, y2);
        } else {
            gg.disableScissor();
        }
    }

    public static void restore() {
        GuiGraphicsExtractor gg = g();
        if (scissorDepth <= 0) {
            curScissor = false;
            gg.disableScissor();
            return;
        }
        scissorDepth--;
        curX1 = SCISSOR_X1[scissorDepth];
        curY1 = SCISSOR_Y1[scissorDepth];
        curX2 = SCISSOR_X2[scissorDepth];
        curY2 = SCISSOR_Y2[scissorDepth];
        curScissor = SCISSOR_ON[scissorDepth];
        if (curScissor) {
            gg.enableScissor(curX1, curY1, curX2, curY2);
        } else {
            gg.disableScissor();
        }
    }

    // --- Images (not supported in native mode — decorative only) -------------------

    public static int loadTexture(String resourcePath) {
        return 0;
    }

    public static void drawImage(int imgId, float x, float y, float w, float h, float alpha) {
        // no-op: corner images are skipped under VulkanMod
    }
}
