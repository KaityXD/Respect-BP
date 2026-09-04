package kat.respect.b2.gui.entity;

import kat.respect.b2.gui.NvgUtil;
import org.lwjgl.nanovg.NVGColor;
import org.lwjgl.nanovg.NVGPaint;

/**
 * Text entity (like HTML <span> or <p>).
 * Features font sizing, alignment, drop shadow, and automatic ellipsis truncation.
 */
public class UIText extends UIEntity {

    private String text = "";
    private float fontSize = 10f;
    private int color = 0xFFFFFFFF;
    private int align = NvgUtil.ALIGN_LEFT_TOP;
    private boolean shadow = false;
    private boolean truncate = true;

    private String cachedDisplay = "";
    private String lastInput = "";
    private float lastCheckW = -1;
    private boolean centerVertically = false;

    public UIText(String text) {
        this.text = text != null ? text : "";
    }

    public UIText text(String text) {
        this.text = text != null ? text : "";
        return this;
    }

    public String getText() {
        return text;
    }

    public UIText size(float fontSize) {
        this.fontSize = fontSize;
        return this;
    }

    public UIText color(int argb) {
        this.color = argb;
        return this;
    }

    public UIText align(int align) {
        this.align = align;
        return this;
    }

    public UIText shadow(boolean shadow) {
        this.shadow = shadow;
        return this;
    }

    public UIText truncate(boolean truncate) {
        this.truncate = truncate;
        return this;
    }

    /** Vertically centers the glyph line inside the entity's own height. */
    public UIText centerY() {
        this.centerVertically = true;
        return this;
    }

    @Override
    protected void renderSelf(long vg, NVGColor col, NVGPaint paint, float mouseX, float mouseY) {
        if (text == null || text.isEmpty()) return;

        float drawY = y;
        if (centerVertically && height > 0) {
            drawY = y + Math.max(0f, (height - fontSize) * 0.5f);
        }

        String toDraw = text;
        if (truncate && width > 10) {
            if (!text.equals(lastInput) || Math.abs(width - lastCheckW) > 1.0f) {
                lastInput = text;
                lastCheckW = width;
                float currentW = NvgUtil.textWidth(vg, text, fontSize);
                if (currentW > width) {
                    // Truncate with ellipsis
                    String el = "...";
                    float elW = NvgUtil.textWidth(vg, el, fontSize);
                    StringBuilder sb = new StringBuilder();
                    for (int i = 0; i < text.length(); i++) {
                        sb.append(text.charAt(i));
                        if (NvgUtil.textWidth(vg, sb.toString(), fontSize) + elW > width) {
                            if (sb.length() > 1) sb.setLength(sb.length() - 1);
                            sb.append(el);
                            break;
                        }
                    }
                    cachedDisplay = sb.toString();
                } else {
                    cachedDisplay = text;
                }
            }
            toDraw = cachedDisplay;
        }

        NvgUtil.setColor(col, color);
        if (shadow) {
            NvgUtil.drawTextShadow(vg, col, col, toDraw, x, drawY, fontSize, align);
        } else {
            NvgUtil.drawText(vg, col, toDraw, x, drawY, fontSize, align);
        }
    }
}
