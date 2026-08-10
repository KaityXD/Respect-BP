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

    // Number of scissor pushes we currently have on the extractor's scissor
    // stack. The extractor's ScissorStack auto-intersects nested pushes and
    // throws on pop when empty — so we only ever pop what we pushed.
    private static int scissorPushes = 0;

    private NativeNvg() {}

    // --- Frame entry ---------------------------------------------------------

    public static boolean active() {
        return ACTIVE;
    }

    public static void beginFrame(GuiGraphicsExtractor graphics, float frameScale, float frameAlpha) {
        CTX.set(graphics);
        scale = frameScale;
        alpha = frameAlpha;
        // Drain any pushes left over from a frame that threw mid-draw. Never
        // pop the extractor's stack otherwise: it throws on an empty stack.
        while (scissorPushes > 0) {
            graphics.disableScissor();
            scissorPushes--;
        }
    }

    public static void endFrame() {
        GuiGraphicsExtractor gg = CTX.get();
        while (scissorPushes > 0 && gg != null) {
            gg.disableScissor();
            scissorPushes--;
        }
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
    //
    // The extractor's ScissorStack is the single source of truth: push() keeps
    // nested rects and auto-intersects the new rect with the current top
    // (degenerate/empty results become a zero-area rect, which clips
    // everything). We just mirror push/pop with enableScissor/disableScissor
    // and count pushes so we never pop an empty stack.

    public static void save() {
        // Nothing to do — the extractor's stack remembers the previous state.
    }

    public static void intersectScissor(float x, float y, float w, float h) {
        g().enableScissor(tx(x), ty(y), tx(x + w), ty(y + h));
        scissorPushes++;
    }

    public static void restore() {
        if (scissorPushes > 0) {
            g().disableScissor();
            scissorPushes--;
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
