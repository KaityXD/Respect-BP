package kat.respect.b2.gui.entity;

import kat.respect.b2.gui.GuiTheme;
import kat.respect.b2.gui.NvgUtil;
import kat.respect.b2.module.setting.ColorSetting;
import net.minecraft.client.input.MouseButtonEvent;
import org.lwjgl.nanovg.NVGColor;
import org.lwjgl.nanovg.NVGPaint;

import java.awt.Color;
import java.util.function.Consumer;

/**
 * Modern compact color picker entity with Saturation/Brightness spectrum,
 * Hue bar, and Alpha slider.
 */
public class UIColorPicker extends UIEntity {

    private static final NVGColor SHARED_C1 = NVGColor.create();
    private static final NVGColor SHARED_C2 = NVGColor.create();

    private final ColorSetting setting;
    private boolean expanded = false;
    private boolean draggingPicker = false;
    private boolean draggingHue = false;
    private boolean draggingAlpha = false;

    public UIColorPicker(ColorSetting setting) {
        this.setting = setting;
        this.height = 22f;
    }

    public boolean isExpanded() {
        return expanded;
    }

    @Override
    public float getHeight() {
        return expanded ? 116f : 22f;
    }

    @Override
    protected void renderSelf(long vg, NVGColor col, NVGPaint paint, float mouseX, float mouseY) {
        this.height = expanded ? 116f : 22f;

        GuiTheme theme = GuiTheme.current();
        int fontColor = theme.fontColor | 0xFF000000;
        int argb = setting.getValue();

        int a = (argb >> 24) & 0xFF;
        int r = (argb >> 16) & 0xFF;
        int g = (argb >> 8) & 0xFF;
        int b = argb & 0xFF;

        float[] hsb = Color.RGBtoHSB(r, g, b, null);
        float hue = hsb[0];
        float sat = hsb[1];
        float bright = hsb[2];

        // Label on left
        NvgUtil.setColor(col, fontColor);
        NvgUtil.drawText(vg, col, setting.getName(), x, y + 4f, 9.5f, NvgUtil.ALIGN_LEFT_TOP);

        // Color Swatch on right
        float swatchW = 28f;
        float swatchH = 14f;
        float swatchX = x + width - swatchW;
        float swatchY = y + 3f;

        NvgUtil.setColor(col, argb);
        NvgUtil.fillRounded(vg, col, swatchX, swatchY, swatchW, swatchH, 3f);
        NvgUtil.setColor(col, 0x30FFFFFF);
        NvgUtil.strokeRounded(vg, col, swatchX - 0.5f, swatchY - 0.5f, swatchW + 1f, swatchH + 1f, 3f, 1f);

        if (!expanded) return;

        // Expanded Picker Box
        float boxW = width;
        float sbY = y + 24f;
        float sbH = 54f;

        int solidRGB = Color.HSBtoRGB(hue, 1f, 1f) & 0xFFFFFF;

        // Base Hue
        NvgUtil.setColor(col, 0xFF000000 | solidRGB);
        NvgUtil.fillRounded(vg, col, x, sbY, boxW, sbH, 3f);

        // White fade left to right
        NvgUtil.setColor(SHARED_C1, 0xFFFFFFFF);
        NvgUtil.setColor(SHARED_C2, 0x00FFFFFF);
        NvgUtil.fillGradient(vg, paint, SHARED_C1, SHARED_C2, x, sbY, boxW, sbH, 3f, false);

        // Black fade bottom to top
        NvgUtil.setColor(SHARED_C1, 0x00000000);
        NvgUtil.setColor(SHARED_C2, 0xFF000000);
        NvgUtil.fillGradient(vg, paint, SHARED_C1, SHARED_C2, x, sbY, boxW, sbH, 3f, true);

        // Sat/Bright cursor
        float curX = x + sat * boxW;
        float curY = sbY + (1f - bright) * sbH;
        NvgUtil.setColor(col, 0xFF000000);
        NvgUtil.strokeCircle(vg, col, curX, curY, 3.5f, 1.5f);
        NvgUtil.setColor(col, 0xFFFFFFFF);
        NvgUtil.strokeCircle(vg, col, curX, curY, 3f, 1f);

        // Hue Bar Slider
        float hueY = sbY + sbH + 6f;
        float barH = 8f;
        float hueSegmentW = boxW / 6f;
        int[] rainbow = { 0xFFFF0000, 0xFFFFFF00, 0xFF00FF00, 0xFF00FFFF, 0xFF0000FF, 0xFFFF00FF, 0xFFFF0000 };
        for (int i = 0; i < 6; i++) {
            NvgUtil.setColor(SHARED_C1, rainbow[i]);
            NvgUtil.setColor(SHARED_C2, rainbow[i + 1]);
            NvgUtil.fillGradient(vg, paint, SHARED_C1, SHARED_C2, x + i * hueSegmentW, hueY, hueSegmentW + 0.5f, barH, 0f, false);
        }
        float hueCursorX = x + hue * boxW;
        NvgUtil.setColor(col, 0xFFFFFFFF);
        NvgUtil.strokeRounded(vg, col, hueCursorX - 2f, hueY - 1f, 4f, barH + 2f, 2f, 1.2f);

        // Alpha Slider
        float alphaY = hueY + barH + 4f;
        NvgUtil.setColor(col, 0xFF181628);
        NvgUtil.fillRounded(vg, col, x, alphaY, boxW, barH, 2f);

        NvgUtil.setColor(SHARED_C1, 0x00FFFFFF & argb);
        NvgUtil.setColor(SHARED_C2, 0xFF000000 | (argb & 0xFFFFFF));
        NvgUtil.fillGradient(vg, paint, SHARED_C1, SHARED_C2, x, alphaY, boxW, barH, 2f, false);

        float alphaCursorX = x + (a / 255f) * boxW;
        NvgUtil.setColor(col, 0xFFFFFFFF);
        NvgUtil.strokeRounded(vg, col, alphaCursorX - 2f, alphaY - 1f, 4f, barH + 2f, 2f, 1.2f);
    }

    private void updatePicker(float mouseX, float mouseY) {
        float boxW = width;
        float sbY = y + 24f;
        float sbH = 54f;

        int argb = setting.getValue();
        int a = (argb >> 24) & 0xFF;
        float[] hsb = Color.RGBtoHSB((argb >> 16) & 0xFF, (argb >> 8) & 0xFF, argb & 0xFF, null);

        float sat = Math.max(0f, Math.min(1f, (mouseX - x) / boxW));
        float bright = Math.max(0f, Math.min(1f, 1f - (mouseY - sbY) / sbH));

        int newRgb = Color.HSBtoRGB(hsb[0], sat, bright) & 0xFFFFFF;
        setting.setValue((a << 24) | newRgb);
    }

    private void updateHue(float mouseX) {
        float boxW = width;
        int argb = setting.getValue();
        int a = (argb >> 24) & 0xFF;
        float[] hsb = Color.RGBtoHSB((argb >> 16) & 0xFF, (argb >> 8) & 0xFF, argb & 0xFF, null);

        float newHue = Math.max(0f, Math.min(1f, (mouseX - x) / boxW));
        int newRgb = Color.HSBtoRGB(newHue, hsb[1], hsb[2]) & 0xFFFFFF;
        setting.setValue((a << 24) | newRgb);
    }

    private void updateAlpha(float mouseX) {
        float boxW = width;
        int argb = setting.getValue();
        float newA = Math.max(0f, Math.min(1f, (mouseX - x) / boxW));
        int aInt = Math.round(newA * 255f);
        setting.setValue((aInt << 24) | (argb & 0x00FFFFFF));
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event) {
        if (!visible || !enabled) return false;
        float mx = (float) event.x();
        float my = (float) event.y();
        int btn = event.buttonInfo().button();

        if (my >= y && my <= y + 22f && mx >= x && mx <= x + width && btn == 0) {
            expanded = !expanded;
            return true;
        }

        if (expanded && btn == 0) {
            float boxW = width;
            float sbY = y + 24f;
            float sbH = 54f;
            float hueY = sbY + sbH + 6f;
            float alphaY = hueY + 8f + 4f;

            if (mx >= x && mx <= x + boxW && my >= sbY && my <= sbY + sbH) {
                draggingPicker = true;
                updatePicker(mx, my);
                return true;
            }
            if (mx >= x && mx <= x + boxW && my >= hueY && my <= hueY + 8f) {
                draggingHue = true;
                updateHue(mx);
                return true;
            }
            if (mx >= x && mx <= x + boxW && my >= alphaY && my <= alphaY + 8f) {
                draggingAlpha = true;
                updateAlpha(mx);
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        draggingPicker = draggingHue = draggingAlpha = false;
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        float mx = (float) event.x();
        float my = (float) event.y();
        if (draggingPicker) {
            updatePicker(mx, my);
            return true;
        }
        if (draggingHue) {
            updateHue(mx);
            return true;
        }
        if (draggingAlpha) {
            updateAlpha(mx);
            return true;
        }
        return super.mouseDragged(event, dragX, dragY);
    }
}
