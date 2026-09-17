package kat.respect.b2.gui.entity;

import kat.respect.b2.gui.GuiTheme;
import kat.respect.b2.gui.NvgUtil;
import kat.respect.b2.module.setting.ColorSetting;
import net.minecraft.client.input.MouseButtonEvent;
import kat.respect.b2.util.ColorUtil;

public class UIColorPicker extends UIEntity {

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
    protected void renderSelf(float mouseX, float mouseY) {
        this.height = expanded ? 116f : 22f;

        GuiTheme theme = GuiTheme.current();
        int fontColor = theme.fontColor | 0xFF000000;
        int argb = setting.getValue();

        int a = (argb >> 24) & 0xFF;
        int r = (argb >> 16) & 0xFF;
        int g = (argb >> 8) & 0xFF;
        int b = argb & 0xFF;

        float[] hsb = ColorUtil.rgbToHsb(r, g, b, null);
        float hue = hsb[0];
        float sat = hsb[1];
        float bright = hsb[2];

        NvgUtil.drawText(setting.getName(), x, y + 4f, 9.5f, fontColor, NvgUtil.ALIGN_LEFT_TOP);

        float swatchW = 28f;
        float swatchH = 14f;
        float swatchX = x + width - swatchW;
        float swatchY = y + 3f;

        NvgUtil.fillRounded(swatchX, swatchY, swatchW, swatchH, 3f, argb);
        NvgUtil.strokeRounded(swatchX - 0.5f, swatchY - 0.5f, swatchW + 1f, swatchH + 1f, 3f, 1f, 0x30FFFFFF);

        if (!expanded) return;

        float boxW = width;
        float sbY = y + 24f;
        float sbH = 54f;

        int solidRGB = ColorUtil.hsbToRgb(hue, 1f, 1f) & 0xFFFFFF;

        NvgUtil.fillRounded(x, sbY, boxW, sbH, 3f, 0xFF000000 | solidRGB);
        NvgUtil.fillGradient(x, sbY, boxW, sbH, 3f, 0xFFFFFFFF, 0x00FFFFFF, false);
        NvgUtil.fillGradient(x, sbY, boxW, sbH, 3f, 0x00000000, 0xFF000000, true);

        float curX = x + sat * boxW;
        float curY = sbY + (1f - bright) * sbH;
        NvgUtil.strokeCircle(curX, curY, 3.5f, 1.5f, 0xFF000000);
        NvgUtil.strokeCircle(curX, curY, 3f, 1f, 0xFFFFFFFF);

        float hueY = sbY + sbH + 6f;
        float barH = 8f;
        float hueSegmentW = boxW / 6f;
        int[] rainbow = { 0xFFFF0000, 0xFFFFFF00, 0xFF00FF00, 0xFF00FFFF, 0xFF0000FF, 0xFFFF00FF, 0xFFFF0000 };
        for (int i = 0; i < 6; i++) {
            NvgUtil.fillGradient(x + i * hueSegmentW, hueY, hueSegmentW + 0.5f, barH, 0f, rainbow[i], rainbow[i + 1], false);
        }
        float hueCursorX = x + hue * boxW;
        NvgUtil.strokeRounded(hueCursorX - 2f, hueY - 1f, 4f, barH + 2f, 2f, 1.2f, 0xFFFFFFFF);

        float alphaY = hueY + barH + 4f;
        NvgUtil.fillRounded(x, alphaY, boxW, barH, 2f, 0xFF181628);
        NvgUtil.fillGradient(x, alphaY, boxW, barH, 2f, 0x00FFFFFF & argb, 0xFF000000 | (argb & 0xFFFFFF), false);

        float alphaCursorX = x + (a / 255f) * boxW;
        NvgUtil.strokeRounded(alphaCursorX - 2f, alphaY - 1f, 4f, barH + 2f, 2f, 1.2f, 0xFFFFFFFF);
    }

    private void updatePicker(float mouseX, float mouseY) {
        float boxW = width;
        float sbY = y + 24f;
        float sbH = 54f;

        int argb = setting.getValue();
        int a = (argb >> 24) & 0xFF;
        float[] hsb = ColorUtil.rgbToHsb((argb >> 16) & 0xFF, (argb >> 8) & 0xFF, argb & 0xFF, null);

        float sat = Math.max(0f, Math.min(1f, (mouseX - x) / boxW));
        float bright = Math.max(0f, Math.min(1f, 1f - (mouseY - sbY) / sbH));

        int newRgb = ColorUtil.hsbToRgb(hsb[0], sat, bright) & 0xFFFFFF;
        setting.setValue((a << 24) | newRgb);
    }

    private void updateHue(float mouseX) {
        float boxW = width;
        int argb = setting.getValue();
        int a = (argb >> 24) & 0xFF;
        float[] hsb = ColorUtil.rgbToHsb((argb >> 16) & 0xFF, (argb >> 8) & 0xFF, argb & 0xFF, null);

        float newHue = Math.max(0f, Math.min(1f, (mouseX - x) / boxW));
        int newRgb = ColorUtil.hsbToRgb(newHue, hsb[1], hsb[2]) & 0xFFFFFF;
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
