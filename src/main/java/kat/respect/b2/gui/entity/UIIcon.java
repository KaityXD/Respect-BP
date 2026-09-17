package kat.respect.b2.gui.entity;

import kat.respect.b2.gui.NvgUtil;

public final class UIIcon {

    private UIIcon() {}

    public static void drawSearch(float cx, float cy, float size, int argb) {
        float r = size * 0.32f;
        float circleCx = cx - size * 0.08f;
        float circleCy = cy - size * 0.08f;
        NvgUtil.strokeCircle(circleCx, circleCy, r, 1.5f, argb);
        NvgUtil.drawLine(circleCx + r * 0.707f, circleCy + r * 0.707f, cx + size * 0.42f, cy + size * 0.42f, 1.8f, argb);
    }

    public static void drawSearch(long dummyVg, float cx, float cy, float size, int argb) {
        drawSearch(cx, cy, size, argb);
    }

    public static void drawClose(float cx, float cy, float size, int argb) {
        float hs = size * 0.34f;
        NvgUtil.drawLine(cx - hs, cy - hs, cx + hs, cy + hs, 1.6f, argb);
        NvgUtil.drawLine(cx + hs, cy - hs, cx - hs, cy + hs, 1.6f, argb);
    }

    public static void drawClose(long dummyVg, float cx, float cy, float size, int argb) {
        drawClose(cx, cy, size, argb);
    }

    public static void drawCheck(float cx, float cy, float size, int argb) {
        float s = size * 0.38f;
        NvgUtil.drawLine(cx - s * 0.85f, cy + s * 0.05f, cx - s * 0.15f, cy + s * 0.70f, 1.7f, argb);
        NvgUtil.drawLine(cx - s * 0.15f, cy + s * 0.70f, cx + s * 0.90f, cy - s * 0.65f, 1.7f, argb);
    }

    public static void drawCheck(long dummyVg, float cx, float cy, float size, int argb) {
        drawCheck(cx, cy, size, argb);
    }

    public static void drawSword(float cx, float cy, float size, int argb) {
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

        NvgUtil.drawLine(guardCenterX, guardCenterY, tipX, tipY, 2.0f, argb);
        NvgUtil.drawLine(g1X, g1Y, g2X, g2Y, 1.8f, argb);
        NvgUtil.drawLine(guardCenterX, guardCenterY, hiltEndX, hiltEndY, 1.6f, argb);
        NvgUtil.fillCircle(hiltEndX - s * 0.08f, hiltEndY + s * 0.08f, 1.3f, argb);
    }

    public static void drawSword(long dummyVg, float cx, float cy, float size, int argb) {
        drawSword(cx, cy, size, argb);
    }

    public static void drawMovement(float cx, float cy, float size, int argb) {
        float s = size * 0.44f;
        float y1 = cy - s * 0.52f;
        float y2 = cy;
        float y3 = cy + s * 0.52f;
        NvgUtil.drawLine(cx - s * 0.45f, y1, cx + s * 0.85f, y1, 1.6f, argb);
        NvgUtil.drawLine(cx - s * 0.85f, y2, cx + s * 0.45f, y2, 1.6f, argb);
        NvgUtil.drawLine(cx - s * 0.65f, y3, cx + s * 0.70f, y3, 1.6f, argb);
    }

    public static void drawMovement(long dummyVg, float cx, float cy, float size, int argb) {
        drawMovement(cx, cy, size, argb);
    }

    public static void drawEye(float cx, float cy, float size, int argb) {
        float rx = size * 0.46f;
        float ry = size * 0.28f;
        NvgUtil.strokeCircle(cx, cy, ry * 1.1f, 1.4f, argb);
        NvgUtil.fillCircle(cx, cy, ry * 0.55f, argb);
    }

    public static void drawEye(long dummyVg, float cx, float cy, float size, int argb) {
        drawEye(cx, cy, size, argb);
    }

    public static void drawCube(float cx, float cy, float size, int argb) {
        float s = size * 0.42f;
        NvgUtil.strokeRect(cx - s * 0.7f, cy - s * 0.7f, s * 1.4f, s * 1.4f, 1.3f, argb);
        NvgUtil.drawLine(cx, cy - s * 0.7f, cx, cy + s * 0.7f, 1.2f, argb);
        NvgUtil.drawLine(cx - s * 0.7f, cy, cx + s * 0.7f, cy, 1.2f, argb);
    }

    public static void drawCube(long dummyVg, float cx, float cy, float size, int argb) {
        drawCube(cx, cy, size, argb);
    }

    public static void drawSliders(float cx, float cy, float size, int argb) {
        float w = size * 0.44f;
        float dy = size * 0.28f;
        float knobR = 2.0f;
        float y1 = cy - dy;
        float y2 = cy + dy;
        float k1 = cx - w * 0.30f;
        float k2 = cx + w * 0.30f;
        NvgUtil.drawLine(cx - w, y1, cx + w, y1, 1.4f, argb);
        NvgUtil.fillCircle(k1, y1, knobR, argb);
        NvgUtil.drawLine(cx - w, y2, cx + w, y2, 1.4f, argb);
        NvgUtil.fillCircle(k2, y2, knobR, argb);
    }

    public static void drawSliders(long dummyVg, float cx, float cy, float size, int argb) {
        drawSliders(cx, cy, size, argb);
    }

    public static void drawInterface(float cx, float cy, float size, int argb) {
        float w = size * 0.44f;
        float h = size * 0.34f;
        float headerY = cy - h + size * 0.26f;
        NvgUtil.strokeRounded(cx - w, cy - h, w * 2f, h * 2f, 2f, 1.3f, argb);
        NvgUtil.drawLine(cx - w, headerY, cx + w, headerY, 1.1f, argb);
    }

    public static void drawInterface(long dummyVg, float cx, float cy, float size, int argb) {
        drawInterface(cx, cy, size, argb);
    }

    public static void drawFolder(float cx, float cy, float size, int argb) {
        float w = size * 0.44f;
        float h = size * 0.32f;
        NvgUtil.strokeRounded(cx - w, cy - h + 2f, w * 2f, h * 2f - 2f, 2f, 1.3f, argb);
    }

    public static void drawFolder(long dummyVg, float cx, float cy, float size, int argb) {
        drawFolder(cx, cy, size, argb);
    }

    public static void drawInfo(float cx, float cy, float size, int argb) {
        float r = size * 0.40f;
        NvgUtil.strokeCircle(cx, cy, r, 1.4f, argb);
        NvgUtil.fillCircle(cx, cy - r * 0.40f, 1.1f, argb);
        NvgUtil.drawLine(cx, cy - r * 0.05f, cx, cy + r * 0.45f, 1.5f, argb);
    }

    public static void drawInfo(long dummyVg, float cx, float cy, float size, int argb) {
        drawInfo(cx, cy, size, argb);
    }

    public static void drawWarning(float cx, float cy, float size, int argb) {
        float s = size * 0.42f;
        NvgUtil.strokeRounded(cx - s, cy - s, s * 2f, s * 2f, 2f, 1.5f, argb);
        NvgUtil.drawLine(cx, cy - s * 0.35f, cx, cy + s * 0.15f, 1.5f, argb);
        NvgUtil.fillCircle(cx, cy + s * 0.48f, 1.1f, argb);
    }

    public static void drawWarning(long dummyVg, float cx, float cy, float size, int argb) {
        drawWarning(cx, cy, size, argb);
    }

    public static void drawGear(float cx, float cy, float size, int argb) {
        float r = size * 0.22f;
        float spokeIn = size * 0.22f;
        float spokeOut = size * 0.44f;
        NvgUtil.strokeCircle(cx, cy, r, 1.4f, argb);
        for (int i = 0; i < 6; i++) {
            double angle = i * Math.PI / 3.0;
            float cos = (float) Math.cos(angle);
            float sin = (float) Math.sin(angle);
            NvgUtil.drawLine(cx + spokeIn * cos, cy + spokeIn * sin, cx + spokeOut * cos, cy + spokeOut * sin, 2.0f, argb);
        }
    }

    public static void drawGear(long dummyVg, float cx, float cy, float size, int argb) {
        drawGear(cx, cy, size, argb);
    }
}
