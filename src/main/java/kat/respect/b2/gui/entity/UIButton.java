package kat.respect.b2.gui.entity;

import kat.respect.b2.gui.GuiTheme;
import kat.respect.b2.gui.NvgUtil;
import net.minecraft.client.input.MouseButtonEvent;
import org.lwjgl.nanovg.NVGColor;
import org.lwjgl.nanovg.NVGPaint;

import java.util.function.Consumer;

/**
 * Clickable interactive button entity with hover effects and optional icon.
 */
public class UIButton extends UIEntity {

    @FunctionalInterface
    public interface IconRenderer {
        void render(long vg, NVGColor col, float cx, float cy, float size, int argb);
    }

    private String text = "";
    private IconRenderer iconRenderer;
    private float iconSize = 14f;
    private int textColor = 0xFFFFFFFF;
    private float fontSize = 10f;
    private boolean pressed = false;

    public UIButton(String text) {
        this.text = text != null ? text : "";
        this.height = 24f;
        this.radius = 6f;
        this.bg = 0xFF201E30;
        this.border = 0x20FFFFFF;
        this.borderWidth = 1f;
    }

    public UIButton text(String text) {
        this.text = text;
        return this;
    }

    public UIButton icon(IconRenderer iconRenderer, float size) {
        this.iconRenderer = iconRenderer;
        this.iconSize = size;
        return this;
    }

    public UIButton textColor(int argb) {
        this.textColor = argb;
        return this;
    }

    public UIButton fontSize(float size) {
        this.fontSize = size;
        return this;
    }

    @Override
    protected void renderSelf(long vg, NVGColor col, NVGPaint paint, float mouseX, float mouseY) {
        float hoverProgress = anim("hover", hovered ? 1.0f : 0.0f, 14.0f);
        float pressProgress = anim("press", pressed ? 1.0f : 0.0f, 20.0f);

        GuiTheme theme = GuiTheme.current();
        int baseBg = bg != 0 ? bg : 0xFF201E30;
        int hoverBg = NvgUtil.brighten(baseBg, 0.18f);
        int curBg = NvgUtil.lerpColor(baseBg, hoverBg, hoverProgress);

        NvgUtil.setColor(col, curBg);
        NvgUtil.fillRounded(vg, col, x, y, width, height, radius);

        int curBorder = NvgUtil.lerpColor(border != 0 ? border : 0x18FFFFFF, 0x50FFFFFF, hoverProgress);
        NvgUtil.setColor(col, curBorder);
        NvgUtil.strokeRounded(vg, col, x - 0.5f, y - 0.5f, width + 1f, height + 1f, radius, 1f);

        int drawTextColor = NvgUtil.lerpColor(textColor, 0xFFFFFFFF, hoverProgress);

        float textStartX = x + width * 0.5f;
        if (iconRenderer != null) {
            float iconCx = (text != null && !text.isEmpty()) ? x + 12f + iconSize * 0.5f : x + width * 0.5f;
            float iconCy = y + height * 0.5f;
            iconRenderer.render(vg, col, iconCx, iconCy, iconSize, drawTextColor);
            if (text != null && !text.isEmpty()) {
                textStartX = iconCx + iconSize * 0.5f + 8f;
                NvgUtil.setColor(col, drawTextColor);
                NvgUtil.drawText(vg, col, text, textStartX, y + (height - fontSize) * 0.5f - 0.5f, fontSize, NvgUtil.ALIGN_LEFT_TOP);
            }
        } else if (text != null && !text.isEmpty()) {
            NvgUtil.setColor(col, drawTextColor);
            NvgUtil.drawText(vg, col, text, textStartX, y + (height - fontSize) * 0.5f - 0.5f, fontSize, NvgUtil.ALIGN_CENTER_TOP);
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event) {
        if (!visible || !enabled) return false;
        if (contains((float) event.x(), (float) event.y())) {
            int btn = event.buttonInfo().button();
            if (btn == 0) {
                pressed = true;
                if (clickListener != null) {
                    clickListener.accept(event);
                    return true;
                }
            } else if (btn == 1 && rightClickListener != null) {
                rightClickListener.accept(event);
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        pressed = false;
        return super.mouseReleased(event);
    }
}
