package kat.respect.b2.gui.components;

import kat.respect.b2.gui.GuiTheme;
import kat.respect.b2.gui.NvgUtil;
import kat.respect.b2.gui.SettingComponent;
import kat.respect.b2.module.setting.ColorSetting;
import net.minecraft.client.input.MouseButtonEvent;
import org.lwjgl.nanovg.NVGColor;
import org.lwjgl.nanovg.NVGPaint;
import org.lwjgl.nanovg.NanoVG;

import kat.respect.b2.util.ColorUtil;

public class ColorPickerComponent extends SettingComponent {
    private static final float BOX_MARGIN = 6f;

    private boolean expanded = false;
    private boolean draggingPicker = false;
    private boolean draggingHue = false;
    private boolean draggingAlpha = false;

    public ColorPickerComponent(ColorSetting setting, int x, int y, int width, int height) {
        super(setting, x, y, width, 18);
    }

    @Override
    public ColorSetting getSetting() {
        return (ColorSetting) super.getSetting();
    }

    @Override
    public int getHeight() {
        return expanded ? 108 : 18;
    }

    @Override
    public void renderNanoVG(long vg, NVGColor col, NVGPaint paint, float mouseX, float mouseY, int fontColor, int accentColor) {
        boolean hovered = isHovered(mouseX, mouseY);
        ColorSetting cs = getSetting();
        int argb = cs.getValue();

        int a = (argb >> 24) & 0xFF;
        int r = (argb >> 16) & 0xFF;
        int g = (argb >> 8) & 0xFF;
        int b = argb & 0xFF;

        float[] hsb = ColorUtil.rgbToHsb(r, g, b, null);
        float hue = hsb[0];
        float sat = hsb[1];
        float bright = hsb[2];

        if (hovered) {
            NvgUtil.setColor(col, GuiTheme.current().pickerBg);
            NvgUtil.fillRounded(vg, col, x, y, width, getHeight(), GuiTheme.radius());
        }

        NvgUtil.setColor(col, fontColor | 0xFF000000);
        NvgUtil.drawText(vg, col, cs.getName(), x + 10f, y + 4.5f, 9.0f, NvgUtil.ALIGN_LEFT_TOP);

        float swatchX = x + width - 24f;
        float swatchY = y + 4f;

        if (expanded) {
            NvgUtil.setColor(col, 0x90FFFFFF);
            NvgUtil.drawChevronDown(vg, col, swatchX - 7f, y + 9f, 2.5f);
        } else {
            NvgUtil.setColor(col, 0x60FFFFFF);
            NvgUtil.drawChevronRight(vg, col, swatchX - 7f, y + 9f, 2.5f);
        }

        NvgUtil.setColor(col, GuiTheme.current().pickerBorder);
        NvgUtil.strokeRect(vg, col, swatchX - 1f, swatchY - 1f, 18f, 11f, 1f);
        NvgUtil.setColor(col, argb);
        NvgUtil.fillRect(vg, col, swatchX, swatchY, 16f, 9f);

        if (!expanded) return;

        float boxW = width - BOX_MARGIN * 2;
        float sbY = y + 18f;
        float sbH = 50f;
        float sx = x + BOX_MARGIN;

        int solidRGB = ColorUtil.hsbToRgb(hue, 1f, 1f) & 0xFFFFFF;
        int pickRGB = ColorUtil.hsbToRgb(hue, sat, bright) & 0xFFFFFF;

        NvgUtil.save(vg);
        NvgUtil.intersectScissor(vg, sx, sbY, boxW, sbH);

        NvgUtil.setColor(col, 0xFF000000 | solidRGB);
        NvgUtil.fillRect(vg, col, sx, sbY, boxW, sbH);

        NVGColor c1 = NVGColor.malloc();
        NVGColor c2 = NVGColor.malloc();
        try {
            NvgUtil.setColor(c1, 0xFFFFFFFF);
            NvgUtil.setColor(c2, 0x00FFFFFF);
            NvgUtil.fillGradient(vg, paint, c1, c2, sx, sbY, boxW, sbH, 0, false);

            NvgUtil.setColor(c1, 0x00000000);
            NvgUtil.setColor(c2, 0xFF000000);
            NvgUtil.fillGradient(vg, paint, c1, c2, sx, sbY, boxW, sbH, 0, true);
        } finally {
            c1.free();
            c2.free();
        }
        NvgUtil.restore(vg);

        NvgUtil.setColor(col, GuiTheme.current().pickerBorder);
        NvgUtil.strokeRect(vg, col, sx - 0.5f, sbY - 0.5f, boxW + 1f, sbH + 1f, 1f);

        float cursorX = sx + sat * boxW;
        float cursorY = sbY + (1f - bright) * sbH;
        NvgUtil.setColor(col, 0xFFFFFFFF);
        NvgUtil.strokeRect(vg, col, cursorX - 2.5f, cursorY - 2.5f, 5f, 5f, 1.2f);

        float hueY = sbY + sbH + 6f;
        float hueH = 10f;
        int segments = 6;
        float segW = boxW / segments;
        NVGColor h1 = NVGColor.malloc();
        NVGColor h2 = NVGColor.malloc();
        try {
            for (int i = 0; i < segments; i++) {
                float hue0 = (float) i / segments;
                float hue1 = (float) (i + 1) / segments;
                NvgUtil.setColor(h1, 0xFF000000 | (ColorUtil.hsbToRgb(hue0, 1f, 1f) & 0xFFFFFF));
                NvgUtil.setColor(h2, 0xFF000000 | (ColorUtil.hsbToRgb(hue1, 1f, 1f) & 0xFFFFFF));
                NvgUtil.fillGradient(vg, paint, h1, h2, sx + i * segW, hueY, segW, hueH, 0, false);
            }
        } finally {
            h1.free();
            h2.free();
        }
        NvgUtil.setColor(col, GuiTheme.current().pickerBorder);
        NvgUtil.strokeRect(vg, col, sx - 0.5f, hueY - 0.5f, boxW + 1f, hueH + 1f, 1f);

        float hueIndicatorX = sx + hue * boxW;
        NvgUtil.setColor(col, 0xFFFFFFFF);
        NvgUtil.fillRect(vg, col, hueIndicatorX - 1f, hueY - 1f, 2f, hueH + 2f);

        float alphaY = hueY + hueH + 6f;
        float alphaH = 10f;

        int strips = 10;
        float stripW = boxW / strips;
        for (int i = 0; i < strips; i++) {
            NvgUtil.setColor(col, (i % 2 == 0) ? 0xFF888899 : 0xFFBBBBCC);
            NvgUtil.fillRect(vg, col, sx + i * stripW, alphaY, stripW, alphaH);
        }

        NvgUtil.setColor(col, 0xFF000000 | pickRGB, a / 255f);
        NvgUtil.fillRect(vg, col, sx, alphaY, boxW, alphaH);

        NvgUtil.setColor(col, GuiTheme.current().pickerBorder);
        NvgUtil.strokeRect(vg, col, sx - 0.5f, alphaY - 0.5f, boxW + 1f, alphaH + 1f, 1f);

        float alphaIndicatorX = sx + (a / 255f) * boxW;
        NvgUtil.setColor(col, 0xFFFFFFFF);
        NvgUtil.fillRect(vg, col, alphaIndicatorX - 1f, alphaY - 1f, 2f, alphaH + 2f);
    }

    private void updateColor(ColorSetting cs, float h, float s, float b, int a) {
        int rgb = ColorUtil.hsbToRgb(h, s, b) & 0xFFFFFF;
        cs.setValue(((a & 0xFF) << 24) | rgb);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        float clickX = (float) event.x();
        float clickY = (float) event.y();
        int btn = event.buttonInfo().button();

        if (clickX >= x && clickX <= x + width && clickY >= y && clickY <= y + 18) {
            if (btn == 0 || btn == 1) {
                expanded = !expanded;
                return true;
            }
        }

        if (!expanded) return false;

        float boxW = width - BOX_MARGIN * 2;
        float sbY = y + 18f;
        float sbH = 50f;
        float hueY = sbY + sbH + 6f;
        float hueH = 10f;
        float alphaY = hueY + hueH + 6f;
        float alphaH = 10f;
        float sx = x + BOX_MARGIN;

        if (clickX >= sx && clickX <= sx + boxW) {
            if (clickY >= sbY && clickY <= sbY + sbH) {
                draggingPicker = true;
                applyClickPosition(clickX, clickY);
                return true;
            } else if (clickY >= hueY && clickY <= hueY + hueH) {
                draggingHue = true;
                applyClickPosition(clickX, clickY);
                return true;
            } else if (clickY >= alphaY && clickY <= alphaY + alphaH) {
                draggingAlpha = true;
                applyClickPosition(clickX, clickY);
                return true;
            }
        }

        return false;
    }

    private void applyClickPosition(float mx, float my) {
        ColorSetting cs = getSetting();
        int argb = cs.getValue();
        int a = (argb >> 24) & 0xFF;
        int r = (argb >> 16) & 0xFF;
        int g = (argb >> 8) & 0xFF;
        int b = argb & 0xFF;
        float[] hsb = ColorUtil.rgbToHsb(r, g, b, null);
        float hue = hsb[0];
        float sat = hsb[1];
        float bright = hsb[2];

        float boxW = Math.max(1f, width - BOX_MARGIN * 2);
        float sbY = y + 18f;
        float sbH = 50f;
        float sx = x + BOX_MARGIN;

        if (draggingPicker) {
            sat = Math.max(0f, Math.min(1f, (mx - sx) / boxW));
            bright = Math.max(0f, Math.min(1f, 1f - (my - sbY) / sbH));
        } else if (draggingHue) {
            hue = Math.max(0f, Math.min(1f, (mx - sx) / boxW));
        } else if (draggingAlpha) {
            a = Math.max(0, Math.min(255, Math.round((mx - sx) / boxW * 255f)));
        }
        updateColor(cs, hue, sat, bright, a);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        draggingPicker = false;
        draggingHue = false;
        draggingAlpha = false;
        return false;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        if (!(draggingPicker || draggingHue || draggingAlpha)) return false;

        ColorSetting cs = getSetting();
        int argb = cs.getValue();
        int a = (argb >> 24) & 0xFF;
        int r = (argb >> 16) & 0xFF;
        int g = (argb >> 8) & 0xFF;
        int b = argb & 0xFF;
        float[] hsb = ColorUtil.rgbToHsb(r, g, b, null);
        float hue = hsb[0];
        float sat = hsb[1];
        float bright = hsb[2];

        float boxW = Math.max(1f, width - BOX_MARGIN * 2);
        float sbY = y + 18f;
        float sbH = 50f;
        float hueY = sbY + sbH + 6f;
        float hueH = 10f;
        float alphaY = hueY + hueH + 6f;
        float alphaH = 10f;
        float sx = x + BOX_MARGIN;

        float mx = (float) event.x();
        float my = (float) event.y();

        if (draggingPicker) {
            sat = Math.max(0f, Math.min(1f, (mx - sx) / boxW));
            bright = Math.max(0f, Math.min(1f, 1f - (my - sbY) / sbH));
        } else if (draggingHue) {
            hue = Math.max(0f, Math.min(1f, (mx - sx) / boxW));
        } else {
            a = Math.max(0, Math.min(255, Math.round((mx - sx) / boxW * 255f)));
        }
        updateColor(cs, hue, sat, bright, a);
        return true;
    }
}
