package kat.respect.b2.gui.entity;

import kat.respect.b2.gui.NvgUtil;
import kat.respect.b2.render.Renderer2D;
import org.lwjgl.nanovg.NVGColor;
import org.lwjgl.nanovg.NanoVG;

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
        float r = size * 0.32f;
        float circleCx = cx - size * 0.08f;
        float circleCy = cy - size * 0.08f;

        if (Renderer2D.isNanoVGActive() && vg > 0) {
            NVGColor c = col != null ? col : SHARED;
            NanoVG.nvgBeginPath(vg);
            NanoVG.nvgCircle(vg, circleCx, circleCy, r);
            NanoVG.nvgStrokeColor(vg, c);
            NanoVG.nvgStrokeWidth(vg, 1.5f);
            NanoVG.nvgStroke(vg);

            NanoVG.nvgBeginPath(vg);
            float hx = circleCx + r * 0.707f;
            float hy = circleCy + r * 0.707f;
            NanoVG.nvgMoveTo(vg, hx, hy);
            NanoVG.nvgLineTo(vg, cx + size * 0.42f, cy + size * 0.42f);
            NanoVG.nvgStrokeColor(vg, c);
            NanoVG.nvgStrokeWidth(vg, 1.8f);
            NanoVG.nvgLineCap(vg, NanoVG.NVG_ROUND);
            NanoVG.nvgStroke(vg);
        } else {
            NvgUtil.strokeCircle(vg, circleCx, circleCy, r, 1.5f, argb);
            NvgUtil.drawLine(vg, circleCx + r * 0.707f, circleCy + r * 0.707f, cx + size * 0.42f, cy + size * 0.42f, 1.8f, argb);
        }
    }

    public static void drawClose(long vg, NVGColor col, float cx, float cy, float size, int argb) {
        setupColor(vg, col, argb);
        float hs = size * 0.34f;
        if (Renderer2D.isNanoVGActive() && vg > 0) {
            NVGColor c = col != null ? col : SHARED;
            NanoVG.nvgBeginPath(vg);
            NanoVG.nvgMoveTo(vg, cx - hs, cy - hs);
            NanoVG.nvgLineTo(vg, cx + hs, cy + hs);
            NanoVG.nvgMoveTo(vg, cx + hs, cy - hs);
            NanoVG.nvgLineTo(vg, cx - hs, cy + hs);
            NanoVG.nvgStrokeColor(vg, c);
            NanoVG.nvgStrokeWidth(vg, 1.6f);
            NanoVG.nvgLineCap(vg, NanoVG.NVG_ROUND);
            NanoVG.nvgStroke(vg);
        } else {
            NvgUtil.drawLine(vg, cx - hs, cy - hs, cx + hs, cy + hs, 1.6f, argb);
            NvgUtil.drawLine(vg, cx + hs, cy - hs, cx - hs, cy + hs, 1.6f, argb);
        }
    }

    public static void drawCheck(long vg, NVGColor col, float cx, float cy, float size, int argb) {
        setupColor(vg, col, argb);
        float s = size * 0.38f;
        if (Renderer2D.isNanoVGActive() && vg > 0) {
            NVGColor c = col != null ? col : SHARED;
            NanoVG.nvgBeginPath(vg);
            NanoVG.nvgMoveTo(vg, cx - s * 0.85f, cy + s * 0.05f);
            NanoVG.nvgLineTo(vg, cx - s * 0.15f, cy + s * 0.70f);
            NanoVG.nvgLineTo(vg, cx + s * 0.90f, cy - s * 0.65f);
            NanoVG.nvgStrokeColor(vg, c);
            NanoVG.nvgStrokeWidth(vg, 1.7f);
            NanoVG.nvgLineCap(vg, NanoVG.NVG_ROUND);
            NanoVG.nvgLineJoin(vg, NanoVG.NVG_ROUND);
            NanoVG.nvgStroke(vg);
        } else {
            NvgUtil.drawLine(vg, cx - s * 0.85f, cy + s * 0.05f, cx - s * 0.15f, cy + s * 0.70f, 1.7f, argb);
            NvgUtil.drawLine(vg, cx - s * 0.15f, cy + s * 0.70f, cx + s * 0.90f, cy - s * 0.65f, 1.7f, argb);
        }
    }

    public static void drawSword(long vg, NVGColor col, float cx, float cy, float size, int argb) {
        setupColor(vg, col, argb);
        float s = size * 0.44f;
        float tipX = cx + s * 0.85f;
        float tipY = cy - s * 0.85f;
        float guardCenterX = cx - s * 0.15f;
        float guardCenterY = cy + s * 0.15f;
        float hiltEndX = cx - s * 0.60f;
        float hiltEndY = cy + s * 0.60f;

        float guardSpread = s * 0.35f;
        float g1X = guardCenterX - guardSpread;
        float g1Y = guardCenterY - guardSpread;
        float g2X = guardCenterX + guardSpread;
        float g2Y = guardCenterY + guardSpread;

        if (Renderer2D.isNanoVGActive() && vg > 0) {
            NVGColor c = col != null ? col : SHARED;

            NanoVG.nvgBeginPath(vg);
            NanoVG.nvgMoveTo(vg, guardCenterX, guardCenterY);
            NanoVG.nvgLineTo(vg, tipX, tipY);
            NanoVG.nvgStrokeColor(vg, c);
            NanoVG.nvgStrokeWidth(vg, 2.0f);
            NanoVG.nvgLineCap(vg, NanoVG.NVG_ROUND);
            NanoVG.nvgStroke(vg);

            NanoVG.nvgBeginPath(vg);
            NanoVG.nvgMoveTo(vg, g1X, g1Y);
            NanoVG.nvgLineTo(vg, g2X, g2Y);
            NanoVG.nvgStrokeColor(vg, c);
            NanoVG.nvgStrokeWidth(vg, 1.8f);
            NanoVG.nvgLineCap(vg, NanoVG.NVG_ROUND);
            NanoVG.nvgStroke(vg);

            NanoVG.nvgBeginPath(vg);
            NanoVG.nvgMoveTo(vg, guardCenterX, guardCenterY);
            NanoVG.nvgLineTo(vg, hiltEndX, hiltEndY);
            NanoVG.nvgStrokeColor(vg, c);
            NanoVG.nvgStrokeWidth(vg, 1.6f);
            NanoVG.nvgLineCap(vg, NanoVG.NVG_ROUND);
            NanoVG.nvgStroke(vg);

            NanoVG.nvgBeginPath(vg);
            NanoVG.nvgCircle(vg, hiltEndX - s * 0.08f, hiltEndY + s * 0.08f, 1.3f);
            NanoVG.nvgFillColor(vg, c);
            NanoVG.nvgFill(vg);
        } else {
            NvgUtil.drawLine(vg, guardCenterX, guardCenterY, tipX, tipY, 2.0f, argb);
            NvgUtil.drawLine(vg, g1X, g1Y, g2X, g2Y, 1.8f, argb);
            NvgUtil.drawLine(vg, guardCenterX, guardCenterY, hiltEndX, hiltEndY, 1.6f, argb);
            NvgUtil.fillCircle(vg, hiltEndX - s * 0.08f, hiltEndY + s * 0.08f, 1.3f, argb);
        }
    }

    public static void drawMovement(long vg, NVGColor col, float cx, float cy, float size, int argb) {
        setupColor(vg, col, argb);
        float s = size * 0.44f;
        float y1 = cy - s * 0.52f;
        float y2 = cy;
        float y3 = cy + s * 0.52f;

        if (Renderer2D.isNanoVGActive() && vg > 0) {
            NVGColor c = col != null ? col : SHARED;
            NanoVG.nvgStrokeColor(vg, c);
            NanoVG.nvgStrokeWidth(vg, 1.6f);
            NanoVG.nvgLineCap(vg, NanoVG.NVG_ROUND);

            NanoVG.nvgBeginPath(vg);
            NanoVG.nvgMoveTo(vg, cx - s * 0.45f, y1);
            NanoVG.nvgLineTo(vg, cx + s * 0.85f, y1);
            NanoVG.nvgStroke(vg);

            NanoVG.nvgBeginPath(vg);
            NanoVG.nvgMoveTo(vg, cx - s * 0.85f, y2);
            NanoVG.nvgLineTo(vg, cx + s * 0.45f, y2);
            NanoVG.nvgStroke(vg);

            NanoVG.nvgBeginPath(vg);
            NanoVG.nvgMoveTo(vg, cx - s * 0.65f, y3);
            NanoVG.nvgLineTo(vg, cx + s * 0.70f, y3);
            NanoVG.nvgStroke(vg);
        } else {
            NvgUtil.drawLine(vg, cx - s * 0.45f, y1, cx + s * 0.85f, y1, 1.6f, argb);
            NvgUtil.drawLine(vg, cx - s * 0.85f, y2, cx + s * 0.45f, y2, 1.6f, argb);
            NvgUtil.drawLine(vg, cx - s * 0.65f, y3, cx + s * 0.70f, y3, 1.6f, argb);
        }
    }

    public static void drawEye(long vg, NVGColor col, float cx, float cy, float size, int argb) {
        setupColor(vg, col, argb);
        float rx = size * 0.46f;
        float ry = size * 0.28f;

        if (Renderer2D.isNanoVGActive() && vg > 0) {
            NVGColor c = col != null ? col : SHARED;

            NanoVG.nvgBeginPath(vg);
            NanoVG.nvgMoveTo(vg, cx - rx, cy);
            NanoVG.nvgQuadTo(vg, cx, cy - ry * 1.55f, cx + rx, cy);
            NanoVG.nvgQuadTo(vg, cx, cy + ry * 1.55f, cx - rx, cy);
            NanoVG.nvgClosePath(vg);
            NanoVG.nvgStrokeColor(vg, c);
            NanoVG.nvgStrokeWidth(vg, 1.5f);
            NanoVG.nvgLineJoin(vg, NanoVG.NVG_ROUND);
            NanoVG.nvgStroke(vg);

            NanoVG.nvgBeginPath(vg);
            NanoVG.nvgCircle(vg, cx, cy, ry * 0.60f);
            NanoVG.nvgFillColor(vg, c);
            NanoVG.nvgFill(vg);
        } else {
            NvgUtil.strokeCircle(vg, cx, cy, ry * 1.1f, 1.4f, argb);
            NvgUtil.fillCircle(vg, cx, cy, ry * 0.55f, argb);
        }
    }

    public static void drawCube(long vg, NVGColor col, float cx, float cy, float size, int argb) {
        setupColor(vg, col, argb);
        float s = size * 0.42f;
        float dx = s * 0.866f;
        float dy = s * 0.500f;

        if (Renderer2D.isNanoVGActive() && vg > 0) {
            NVGColor c = col != null ? col : SHARED;

            NanoVG.nvgBeginPath(vg);
            NanoVG.nvgMoveTo(vg, cx, cy - s);
            NanoVG.nvgLineTo(vg, cx + dx, cy - dy);
            NanoVG.nvgLineTo(vg, cx + dx, cy + dy);
            NanoVG.nvgLineTo(vg, cx, cy + s);
            NanoVG.nvgLineTo(vg, cx - dx, cy + dy);
            NanoVG.nvgLineTo(vg, cx - dx, cy - dy);
            NanoVG.nvgClosePath(vg);
            NanoVG.nvgStrokeColor(vg, c);
            NanoVG.nvgStrokeWidth(vg, 1.4f);
            NanoVG.nvgLineJoin(vg, NanoVG.NVG_ROUND);
            NanoVG.nvgStroke(vg);

            NanoVG.nvgBeginPath(vg);
            NanoVG.nvgMoveTo(vg, cx, cy);
            NanoVG.nvgLineTo(vg, cx, cy + s);

            NanoVG.nvgMoveTo(vg, cx, cy);
            NanoVG.nvgLineTo(vg, cx - dx, cy - dy);

            NanoVG.nvgMoveTo(vg, cx, cy);
            NanoVG.nvgLineTo(vg, cx + dx, cy - dy);

            NanoVG.nvgStrokeColor(vg, c);
            NanoVG.nvgStrokeWidth(vg, 1.3f);
            NanoVG.nvgLineCap(vg, NanoVG.NVG_ROUND);
            NanoVG.nvgStroke(vg);
        } else {
            NvgUtil.strokeRect(vg, cx - s * 0.7f, cy - s * 0.7f, s * 1.4f, s * 1.4f, 1.3f, argb);
            NvgUtil.drawLine(vg, cx, cy - s * 0.7f, cx, cy + s * 0.7f, 1.2f, argb);
            NvgUtil.drawLine(vg, cx - s * 0.7f, cy, cx + s * 0.7f, cy, 1.2f, argb);
        }
    }

    public static void drawSliders(long vg, NVGColor col, float cx, float cy, float size, int argb) {
        setupColor(vg, col, argb);
        float w = size * 0.44f;
        float dy = size * 0.28f;
        float knobR = 2.0f;

        float y1 = cy - dy;
        float y2 = cy + dy;
        float k1 = cx - w * 0.30f;
        float k2 = cx + w * 0.30f;

        if (Renderer2D.isNanoVGActive() && vg > 0) {
            NVGColor c = col != null ? col : SHARED;

            NanoVG.nvgBeginPath(vg);
            NanoVG.nvgMoveTo(vg, cx - w, y1);
            NanoVG.nvgLineTo(vg, cx + w, y1);
            NanoVG.nvgMoveTo(vg, cx - w, y2);
            NanoVG.nvgLineTo(vg, cx + w, y2);
            NanoVG.nvgStrokeColor(vg, c);
            NanoVG.nvgStrokeWidth(vg, 1.4f);
            NanoVG.nvgLineCap(vg, NanoVG.NVG_ROUND);
            NanoVG.nvgStroke(vg);

            NanoVG.nvgBeginPath(vg);
            NanoVG.nvgCircle(vg, k1, y1, knobR);
            NanoVG.nvgCircle(vg, k2, y2, knobR);
            NanoVG.nvgFillColor(vg, c);
            NanoVG.nvgFill(vg);
        } else {
            NvgUtil.drawLine(vg, cx - w, y1, cx + w, y1, 1.4f, argb);
            NvgUtil.fillCircle(vg, k1, y1, knobR, argb);
            NvgUtil.drawLine(vg, cx - w, y2, cx + w, y2, 1.4f, argb);
            NvgUtil.fillCircle(vg, k2, y2, knobR, argb);
        }
    }

    public static void drawInterface(long vg, NVGColor col, float cx, float cy, float size, int argb) {
        setupColor(vg, col, argb);
        float w = size * 0.44f;
        float h = size * 0.34f;
        float headerY = cy - h + size * 0.26f;
        float sidebarX = cx - w + size * 0.30f;

        if (Renderer2D.isNanoVGActive() && vg > 0) {
            NVGColor c = col != null ? col : SHARED;

            NanoVG.nvgBeginPath(vg);
            NanoVG.nvgRoundedRect(vg, cx - w, cy - h, w * 2f, h * 2f, 2.0f);
            NanoVG.nvgStrokeColor(vg, c);
            NanoVG.nvgStrokeWidth(vg, 1.4f);
            NanoVG.nvgStroke(vg);

            NanoVG.nvgBeginPath(vg);
            NanoVG.nvgMoveTo(vg, cx - w, headerY);
            NanoVG.nvgLineTo(vg, cx + w, headerY);
            NanoVG.nvgMoveTo(vg, sidebarX, headerY);
            NanoVG.nvgLineTo(vg, sidebarX, cy + h);
            NanoVG.nvgStrokeColor(vg, c);
            NanoVG.nvgStrokeWidth(vg, 1.2f);
            NanoVG.nvgStroke(vg);
        } else {
            NvgUtil.strokeRounded(vg, cx - w, cy - h, w * 2f, h * 2f, 2f, 1.3f, argb);
            NvgUtil.drawLine(vg, cx - w, headerY, cx + w, headerY, 1.1f, argb);
        }
    }

    public static void drawFolder(long vg, NVGColor col, float cx, float cy, float size, int argb) {
        setupColor(vg, col, argb);
        float w = size * 0.44f;
        float h = size * 0.32f;
        float tabW = w * 0.40f;
        float tabH = h * 0.35f;

        if (Renderer2D.isNanoVGActive() && vg > 0) {
            NVGColor c = col != null ? col : SHARED;

            NanoVG.nvgBeginPath(vg);
            NanoVG.nvgMoveTo(vg, cx - w, cy + h);
            NanoVG.nvgLineTo(vg, cx - w, cy - h + tabH);
            NanoVG.nvgLineTo(vg, cx - w + tabW, cy - h + tabH);
            NanoVG.nvgLineTo(vg, cx - w + tabW + 2f, cy - h);
            NanoVG.nvgLineTo(vg, cx + w, cy - h);
            NanoVG.nvgLineTo(vg, cx + w, cy + h);
            NanoVG.nvgClosePath(vg);
            NanoVG.nvgStrokeColor(vg, c);
            NanoVG.nvgStrokeWidth(vg, 1.4f);
            NanoVG.nvgLineJoin(vg, NanoVG.NVG_ROUND);
            NanoVG.nvgStroke(vg);
        } else {
            NvgUtil.strokeRounded(vg, cx - w, cy - h + 2f, w * 2f, h * 2f - 2f, 2f, 1.3f, argb);
        }
    }

    public static void drawInfo(long vg, NVGColor col, float cx, float cy, float size, int argb) {
        setupColor(vg, col, argb);
        float r = size * 0.40f;
        if (Renderer2D.isNanoVGActive() && vg > 0) {
            NVGColor c = col != null ? col : SHARED;
            NanoVG.nvgBeginPath(vg);
            NanoVG.nvgCircle(vg, cx, cy, r);
            NanoVG.nvgStrokeColor(vg, c);
            NanoVG.nvgStrokeWidth(vg, 1.4f);
            NanoVG.nvgStroke(vg);

            NanoVG.nvgBeginPath(vg);
            NanoVG.nvgCircle(vg, cx, cy - r * 0.40f, 1.1f);
            NanoVG.nvgFillColor(vg, c);
            NanoVG.nvgFill(vg);

            NanoVG.nvgBeginPath(vg);
            NanoVG.nvgMoveTo(vg, cx, cy - r * 0.05f);
            NanoVG.nvgLineTo(vg, cx, cy + r * 0.45f);
            NanoVG.nvgStrokeColor(vg, c);
            NanoVG.nvgStrokeWidth(vg, 1.5f);
            NanoVG.nvgLineCap(vg, NanoVG.NVG_ROUND);
            NanoVG.nvgStroke(vg);
        } else {
            NvgUtil.strokeCircle(vg, cx, cy, r, 1.4f, argb);
            NvgUtil.fillCircle(vg, cx, cy - r * 0.40f, 1.1f, argb);
            NvgUtil.drawLine(vg, cx, cy - r * 0.05f, cx, cy + r * 0.45f, 1.5f, argb);
        }
    }

    public static void drawWarning(long vg, NVGColor col, float cx, float cy, float size, int argb) {
        setupColor(vg, col, argb);
        float s = size * 0.42f;
        if (Renderer2D.isNanoVGActive() && vg > 0) {
            NVGColor c = col != null ? col : SHARED;
            NanoVG.nvgBeginPath(vg);
            NanoVG.nvgMoveTo(vg, cx, cy - s);
            NanoVG.nvgLineTo(vg, cx + s * 0.90f, cy + s * 0.75f);
            NanoVG.nvgLineTo(vg, cx - s * 0.90f, cy + s * 0.75f);
            NanoVG.nvgClosePath(vg);
            NanoVG.nvgStrokeColor(vg, c);
            NanoVG.nvgStrokeWidth(vg, 1.5f);
            NanoVG.nvgLineJoin(vg, NanoVG.NVG_ROUND);
            NanoVG.nvgStroke(vg);

            NanoVG.nvgBeginPath(vg);
            NanoVG.nvgMoveTo(vg, cx, cy - s * 0.35f);
            NanoVG.nvgLineTo(vg, cx, cy + s * 0.15f);
            NanoVG.nvgStrokeColor(vg, c);
            NanoVG.nvgStrokeWidth(vg, 1.5f);
            NanoVG.nvgLineCap(vg, NanoVG.NVG_ROUND);
            NanoVG.nvgStroke(vg);

            NanoVG.nvgBeginPath(vg);
            NanoVG.nvgCircle(vg, cx, cy + s * 0.48f, 1.1f);
            NanoVG.nvgFillColor(vg, c);
            NanoVG.nvgFill(vg);
        } else {
            NvgUtil.strokeRounded(vg, cx - s, cy - s, s * 2f, s * 2f, 2f, 1.5f, argb);
            NvgUtil.drawLine(vg, cx, cy - s * 0.35f, cx, cy + s * 0.15f, 1.5f, argb);
            NvgUtil.fillCircle(vg, cx, cy + s * 0.48f, 1.1f, argb);
        }
    }

    public static void drawGear(long vg, NVGColor col, float cx, float cy, float size, int argb) {
        setupColor(vg, col, argb);
        float r = size * 0.22f;
        float spokeIn = size * 0.22f;
        float spokeOut = size * 0.44f;

        if (Renderer2D.isNanoVGActive() && vg > 0) {
            NVGColor c = col != null ? col : SHARED;

            NanoVG.nvgBeginPath(vg);
            NanoVG.nvgCircle(vg, cx, cy, r);
            NanoVG.nvgStrokeColor(vg, c);
            NanoVG.nvgStrokeWidth(vg, 1.4f);
            NanoVG.nvgStroke(vg);

            NanoVG.nvgBeginPath(vg);
            for (int i = 0; i < 6; i++) {
                double angle = i * Math.PI / 3.0;
                float cos = (float) Math.cos(angle);
                float sin = (float) Math.sin(angle);
                NanoVG.nvgMoveTo(vg, cx + spokeIn * cos, cy + spokeIn * sin);
                NanoVG.nvgLineTo(vg, cx + spokeOut * cos, cy + spokeOut * sin);
            }
            NanoVG.nvgStrokeColor(vg, c);
            NanoVG.nvgStrokeWidth(vg, 2.0f);
            NanoVG.nvgLineCap(vg, NanoVG.NVG_ROUND);
            NanoVG.nvgStroke(vg);
        } else {
            NvgUtil.strokeCircle(vg, cx, cy, r, 1.4f, argb);
            for (int i = 0; i < 6; i++) {
                double angle = i * Math.PI / 3.0;
                float cos = (float) Math.cos(angle);
                float sin = (float) Math.sin(angle);
                NvgUtil.drawLine(vg, cx + spokeIn * cos, cy + spokeIn * sin, cx + spokeOut * cos, cy + spokeOut * sin, 2.0f, argb);
            }
        }
    }
}
