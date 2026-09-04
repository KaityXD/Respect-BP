package kat.respect.b2.gui.entity;

import kat.respect.b2.gui.NvgUtil;
import kat.respect.b2.render.Renderer2D;
import org.lwjgl.nanovg.NVGColor;
import org.lwjgl.nanovg.NanoVG;

/**
 * High-performance, anti-aliased vector icon renderer for ClickGUI and HUD.
 * Renders smoothly at any resolution and scale across NanoVG and Blaze3D.
 */
public final class UIIcon {

    private static final NVGColor SHARED = NVGColor.create();

    private UIIcon() {}

    private static void setupColor(long vg, NVGColor col, int argb) {
        NVGColor c = col != null ? col : SHARED;
        NvgUtil.setColor(c, argb);
        if (Renderer2D.isNanoVGActive() && vg > 0) {
            NanoVG.nvgStrokeColor(vg, c);
            NanoVG.nvgFillColor(vg, c);
        }
    }

    public static void drawSearch(long vg, NVGColor col, float cx, float cy, float size, int argb) {
        setupColor(vg, col, argb);
        float r = size * 0.35f;
        float circleCx = cx - size * 0.12f;
        float circleCy = cy - size * 0.12f;

        if (Renderer2D.isNanoVGActive() && vg > 0) {
            NVGColor c = col != null ? col : SHARED;
            NanoVG.nvgBeginPath(vg);
            NanoVG.nvgCircle(vg, circleCx, circleCy, r);
            NanoVG.nvgStrokeColor(vg, c);
            NanoVG.nvgStrokeWidth(vg, 1.4f);
            NanoVG.nvgStroke(vg);

            NanoVG.nvgBeginPath(vg);
            float hx = circleCx + r * 0.707f;
            float hy = circleCy + r * 0.707f;
            NanoVG.nvgMoveTo(vg, hx, hy);
            NanoVG.nvgLineTo(vg, cx + size * 0.42f, cy + size * 0.42f);
            NanoVG.nvgStrokeColor(vg, c);
            NanoVG.nvgStrokeWidth(vg, 1.5f);
            NanoVG.nvgStroke(vg);
        } else {
            NvgUtil.strokeCircle(vg, circleCx, circleCy, r, 1.4f, argb);
            NvgUtil.drawLine(vg, circleCx + r * 0.707f, circleCy + r * 0.707f, cx + size * 0.42f, cy + size * 0.42f, 1.5f, argb);
        }
    }

    public static void drawClose(long vg, NVGColor col, float cx, float cy, float size, int argb) {
        setupColor(vg, col, argb);
        float hs = size * 0.35f;
        if (Renderer2D.isNanoVGActive() && vg > 0) {
            NVGColor c = col != null ? col : SHARED;
            NanoVG.nvgBeginPath(vg);
            NanoVG.nvgMoveTo(vg, cx - hs, cy - hs);
            NanoVG.nvgLineTo(vg, cx + hs, cy + hs);
            NanoVG.nvgMoveTo(vg, cx + hs, cy - hs);
            NanoVG.nvgLineTo(vg, cx - hs, cy + hs);
            NanoVG.nvgStrokeColor(vg, c);
            NanoVG.nvgStrokeWidth(vg, 1.5f);
            NanoVG.nvgStroke(vg);
        } else {
            NvgUtil.drawLine(vg, cx - hs, cy - hs, cx + hs, cy + hs, 1.5f, argb);
            NvgUtil.drawLine(vg, cx + hs, cy - hs, cx - hs, cy + hs, 1.5f, argb);
        }
    }

    public static void drawSword(long vg, NVGColor col, float cx, float cy, float size, int argb) {
        setupColor(vg, col, argb);
        float s = size * 0.45f;
        if (Renderer2D.isNanoVGActive() && vg > 0) {
            NVGColor c = col != null ? col : SHARED;
            // Blade line
            NanoVG.nvgBeginPath(vg);
            NanoVG.nvgMoveTo(vg, cx + s * 0.85f, cy - s * 0.85f);
            NanoVG.nvgLineTo(vg, cx - s * 0.25f, cy + s * 0.25f);
            NanoVG.nvgStrokeColor(vg, c);
            NanoVG.nvgStrokeWidth(vg, 1.8f);
            NanoVG.nvgStroke(vg);

            // Crossguard
            NanoVG.nvgBeginPath(vg);
            NanoVG.nvgMoveTo(vg, cx - s * 0.55f, cy + s * 0.05f);
            NanoVG.nvgLineTo(vg, cx - s * 0.05f, cy + s * 0.55f);
            NanoVG.nvgStrokeColor(vg, c);
            NanoVG.nvgStrokeWidth(vg, 1.6f);
            NanoVG.nvgStroke(vg);

            // Hilt handle
            NanoVG.nvgBeginPath(vg);
            NanoVG.nvgMoveTo(vg, cx - s * 0.30f, cy + s * 0.30f);
            NanoVG.nvgLineTo(vg, cx - s * 0.70f, cy + s * 0.70f);
            NanoVG.nvgStrokeColor(vg, c);
            NanoVG.nvgStrokeWidth(vg, 1.4f);
            NanoVG.nvgStroke(vg);
        } else {
            NvgUtil.drawLine(vg, cx + s * 0.85f, cy - s * 0.85f, cx - s * 0.25f, cy + s * 0.25f, 1.8f, argb);
            NvgUtil.drawLine(vg, cx - s * 0.55f, cy + s * 0.05f, cx - s * 0.05f, cy + s * 0.55f, 1.6f, argb);
            NvgUtil.drawLine(vg, cx - s * 0.30f, cy + s * 0.30f, cx - s * 0.70f, cy + s * 0.70f, 1.4f, argb);
        }
    }

    public static void drawMovement(long vg, NVGColor col, float cx, float cy, float size, int argb) {
        setupColor(vg, col, argb);
        float s = size * 0.42f;
        if (Renderer2D.isNanoVGActive() && vg > 0) {
            NVGColor c = col != null ? col : SHARED;
            NanoVG.nvgBeginPath(vg);
            NanoVG.nvgMoveTo(vg, cx - s * 0.7f, cy - s * 0.6f);
            NanoVG.nvgLineTo(vg, cx + s * 0.2f, cy);
            NanoVG.nvgLineTo(vg, cx - s * 0.7f, cy + s * 0.6f);
            NanoVG.nvgStrokeColor(vg, c);
            NanoVG.nvgStrokeWidth(vg, 1.6f);
            NanoVG.nvgStroke(vg);

            NanoVG.nvgBeginPath(vg);
            NanoVG.nvgMoveTo(vg, cx - s * 0.1f, cy - s * 0.6f);
            NanoVG.nvgLineTo(vg, cx + s * 0.8f, cy);
            NanoVG.nvgLineTo(vg, cx - s * 0.1f, cy + s * 0.6f);
            NanoVG.nvgStrokeColor(vg, c);
            NanoVG.nvgStrokeWidth(vg, 1.6f);
            NanoVG.nvgStroke(vg);
        } else {
            NvgUtil.drawLine(vg, cx - s * 0.7f, cy - s * 0.6f, cx + s * 0.2f, cy, 1.6f, argb);
            NvgUtil.drawLine(vg, cx + s * 0.2f, cy, cx - s * 0.7f, cy + s * 0.6f, 1.6f, argb);
            NvgUtil.drawLine(vg, cx - s * 0.1f, cy - s * 0.6f, cx + s * 0.8f, cy, 1.6f, argb);
            NvgUtil.drawLine(vg, cx + s * 0.8f, cy, cx - s * 0.1f, cy + s * 0.6f, 1.6f, argb);
        }
    }

    public static void drawEye(long vg, NVGColor col, float cx, float cy, float size, int argb) {
        setupColor(vg, col, argb);
        float rx = size * 0.45f;
        float ry = size * 0.28f;
        if (Renderer2D.isNanoVGActive() && vg > 0) {
            NVGColor c = col != null ? col : SHARED;
            NanoVG.nvgBeginPath(vg);
            NanoVG.nvgMoveTo(vg, cx - rx, cy);
            NanoVG.nvgQuadTo(vg, cx, cy - ry * 1.5f, cx + rx, cy);
            NanoVG.nvgQuadTo(vg, cx, cy + ry * 1.5f, cx - rx, cy);
            NanoVG.nvgClosePath(vg);
            NanoVG.nvgStrokeColor(vg, c);
            NanoVG.nvgStrokeWidth(vg, 1.4f);
            NanoVG.nvgStroke(vg);

            // Pupil
            NanoVG.nvgBeginPath(vg);
            NanoVG.nvgCircle(vg, cx, cy, ry * 0.6f);
            NanoVG.nvgFillColor(vg, c);
            NanoVG.nvgFill(vg);
        } else {
            NvgUtil.strokeCircle(vg, cx, cy, ry, 1.4f, argb);
            NvgUtil.fillCircle(vg, cx, cy, ry * 0.5f, argb);
        }
    }

    public static void drawCube(long vg, NVGColor col, float cx, float cy, float size, int argb) {
        setupColor(vg, col, argb);
        float s = size * 0.40f;
        float dy = s * 0.55f;
        if (Renderer2D.isNanoVGActive() && vg > 0) {
            NVGColor c = col != null ? col : SHARED;
            // Top diamond
            NanoVG.nvgBeginPath(vg);
            NanoVG.nvgMoveTo(vg, cx, cy - s);
            NanoVG.nvgLineTo(vg, cx + s * 0.866f, cy - dy * 0.5f);
            NanoVG.nvgLineTo(vg, cx, cy);
            NanoVG.nvgLineTo(vg, cx - s * 0.866f, cy - dy * 0.5f);
            NanoVG.nvgClosePath(vg);
            NanoVG.nvgStrokeColor(vg, c);
            NanoVG.nvgStrokeWidth(vg, 1.3f);
            NanoVG.nvgStroke(vg);

            // Center vertical edge
            NanoVG.nvgBeginPath(vg);
            NanoVG.nvgMoveTo(vg, cx, cy);
            NanoVG.nvgLineTo(vg, cx, cy + s);
            // Left edge
            NanoVG.nvgMoveTo(vg, cx - s * 0.866f, cy - dy * 0.5f);
            NanoVG.nvgLineTo(vg, cx - s * 0.866f, cy + dy * 0.5f);
            NanoVG.nvgLineTo(vg, cx, cy + s);
            // Right edge
            NanoVG.nvgMoveTo(vg, cx + s * 0.866f, cy - dy * 0.5f);
            NanoVG.nvgLineTo(vg, cx + s * 0.866f, cy + dy * 0.5f);
            NanoVG.nvgLineTo(vg, cx, cy + s);
            NanoVG.nvgStrokeColor(vg, c);
            NanoVG.nvgStrokeWidth(vg, 1.3f);
            NanoVG.nvgStroke(vg);
        } else {
            NvgUtil.strokeRect(vg, cx - s * 0.7f, cy - s * 0.7f, s * 1.4f, s * 1.4f, 1.3f, argb);
        }
    }

    public static void drawSliders(long vg, NVGColor col, float cx, float cy, float size, int argb) {
        setupColor(vg, col, argb);
        float w = size * 0.42f;
        float h = size * 0.35f;
        if (Renderer2D.isNanoVGActive() && vg > 0) {
            NVGColor c = col != null ? col : SHARED;
            // Track 1
            NanoVG.nvgBeginPath(vg);
            NanoVG.nvgMoveTo(vg, cx - w, cy - h * 0.55f);
            NanoVG.nvgLineTo(vg, cx + w, cy - h * 0.55f);
            NanoVG.nvgStrokeColor(vg, c);
            NanoVG.nvgStrokeWidth(vg, 1.4f);
            NanoVG.nvgStroke(vg);
            // Knob 1
            NanoVG.nvgBeginPath(vg);
            NanoVG.nvgCircle(vg, cx - w * 0.3f, cy - h * 0.55f, 2.2f);
            NanoVG.nvgFillColor(vg, c);
            NanoVG.nvgFill(vg);

            // Track 2
            NanoVG.nvgBeginPath(vg);
            NanoVG.nvgMoveTo(vg, cx - w, cy + h * 0.55f);
            NanoVG.nvgLineTo(vg, cx + w, cy + h * 0.55f);
            NanoVG.nvgStrokeColor(vg, c);
            NanoVG.nvgStrokeWidth(vg, 1.4f);
            NanoVG.nvgStroke(vg);
            // Knob 2
            NanoVG.nvgBeginPath(vg);
            NanoVG.nvgCircle(vg, cx + w * 0.3f, cy + h * 0.55f, 2.2f);
            NanoVG.nvgFillColor(vg, c);
            NanoVG.nvgFill(vg);
        } else {
            NvgUtil.drawLine(vg, cx - w, cy - h * 0.55f, cx + w, cy - h * 0.55f, 1.4f, argb);
            NvgUtil.fillCircle(vg, cx - w * 0.3f, cy - h * 0.55f, 2.2f, argb);
            NvgUtil.drawLine(vg, cx - w, cy + h * 0.55f, cx + w, cy + h * 0.55f, 1.4f, argb);
            NvgUtil.fillCircle(vg, cx + w * 0.3f, cy + h * 0.55f, 2.2f, argb);
        }
    }

    public static void drawInterface(long vg, NVGColor col, float cx, float cy, float size, int argb) {
        setupColor(vg, col, argb);
        float w = size * 0.44f;
        float h = size * 0.34f;
        NvgUtil.strokeRounded(vg, cx - w, cy - h, w * 2f, h * 2f, 2f, 1.3f, argb);
        NvgUtil.drawLine(vg, cx - w, cy - h + 5f, cx + w, cy - h + 5f, 1.2f, argb);
        NvgUtil.drawLine(vg, cx - w + 6f, cy - h + 5f, cx - w + 6f, cy + h, 1.2f, argb);
    }

    public static void drawFolder(long vg, NVGColor col, float cx, float cy, float size, int argb) {
        setupColor(vg, col, argb);
        float w = size * 0.44f;
        float h = size * 0.32f;
        if (Renderer2D.isNanoVGActive() && vg > 0) {
            NVGColor c = col != null ? col : SHARED;
            NanoVG.nvgBeginPath(vg);
            NanoVG.nvgMoveTo(vg, cx - w, cy - h + 3f);
            NanoVG.nvgLineTo(vg, cx - w * 0.3f, cy - h + 3f);
            NanoVG.nvgLineTo(vg, cx - w * 0.1f, cy - h + 5f);
            NanoVG.nvgLineTo(vg, cx + w, cy - h + 5f);
            NanoVG.nvgLineTo(vg, cx + w, cy + h);
            NanoVG.nvgLineTo(vg, cx - w, cy + h);
            NanoVG.nvgClosePath(vg);
            NanoVG.nvgStrokeColor(vg, c);
            NanoVG.nvgStrokeWidth(vg, 1.3f);
            NanoVG.nvgStroke(vg);
        } else {
            NvgUtil.strokeRounded(vg, cx - w, cy - h + 4f, w * 2f, h * 2f - 4f, 2f, 1.3f, argb);
        }
    }

    public static void drawCheck(long vg, NVGColor col, float cx, float cy, float size, int argb) {
        setupColor(vg, col, argb);
        float s = size * 0.35f;
        if (Renderer2D.isNanoVGActive() && vg > 0) {
            NVGColor c = col != null ? col : SHARED;
            NanoVG.nvgBeginPath(vg);
            NanoVG.nvgMoveTo(vg, cx - s * 0.8f, cy);
            NanoVG.nvgLineTo(vg, cx - s * 0.1f, cy + s * 0.7f);
            NanoVG.nvgLineTo(vg, cx + s * 0.9f, cy - s * 0.6f);
            NanoVG.nvgStrokeColor(vg, c);
            NanoVG.nvgStrokeWidth(vg, 1.6f);
            NanoVG.nvgStroke(vg);
        } else {
            NvgUtil.drawLine(vg, cx - s * 0.8f, cy, cx - s * 0.1f, cy + s * 0.7f, 1.6f, argb);
            NvgUtil.drawLine(vg, cx - s * 0.1f, cy + s * 0.7f, cx + s * 0.9f, cy - s * 0.6f, 1.6f, argb);
        }
    }

    public static void drawInfo(long vg, NVGColor col, float cx, float cy, float size, int argb) {
        setupColor(vg, col, argb);
        float r = size * 0.40f;
        NvgUtil.strokeCircle(vg, cx, cy, r, 1.4f, argb);
        NvgUtil.fillCircle(vg, cx, cy - r * 0.42f, 1.2f, argb);
        NvgUtil.drawLine(vg, cx, cy - r * 0.1f, cx, cy + r * 0.5f, 1.4f, argb);
    }

    public static void drawWarning(long vg, NVGColor col, float cx, float cy, float size, int argb) {
        setupColor(vg, col, argb);
        float s = size * 0.42f;
        if (Renderer2D.isNanoVGActive() && vg > 0) {
            NVGColor c = col != null ? col : SHARED;
            NanoVG.nvgBeginPath(vg);
            NanoVG.nvgMoveTo(vg, cx, cy - s);
            NanoVG.nvgLineTo(vg, cx + s * 0.9f, cy + s * 0.8f);
            NanoVG.nvgLineTo(vg, cx - s * 0.9f, cy + s * 0.8f);
            NanoVG.nvgClosePath(vg);
            NanoVG.nvgStrokeColor(vg, c);
            NanoVG.nvgStrokeWidth(vg, 1.4f);
            NanoVG.nvgStroke(vg);
        } else {
            NvgUtil.strokeRounded(vg, cx - s, cy - s, s * 2f, s * 2f, 2f, 1.4f, argb);
        }
        NvgUtil.drawLine(vg, cx, cy - s * 0.35f, cx, cy + s * 0.15f, 1.4f, argb);
        NvgUtil.fillCircle(vg, cx, cy + s * 0.50f, 1.1f, argb);
    }

    public static void drawGear(long vg, NVGColor col, float cx, float cy, float size, int argb) {
        setupColor(vg, col, argb);
        float r = size * 0.28f;
        NvgUtil.strokeCircle(vg, cx, cy, r, 1.5f, argb);
        NvgUtil.fillCircle(vg, cx, cy, r * 0.45f, argb);
    }
}
