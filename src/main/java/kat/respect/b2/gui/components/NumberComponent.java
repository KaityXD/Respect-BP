package kat.respect.b2.gui.components;

import kat.respect.b2.gui.GuiTheme;
import kat.respect.b2.gui.NvgUtil;
import kat.respect.b2.gui.SettingComponent;
import kat.respect.b2.module.setting.NumberSetting;
import net.minecraft.client.input.MouseButtonEvent;
import org.lwjgl.nanovg.NVGColor;
import org.lwjgl.nanovg.NVGPaint;

public class NumberComponent extends SettingComponent {
    private boolean dragging = false;

    public NumberComponent(NumberSetting setting, int x, int y, int width, int height) {
        super(setting, x, y, width, 18);
    }

    @Override
    public NumberSetting getSetting() {
        return (NumberSetting) super.getSetting();
    }

    @Override
    public int getHeight() {
        return 18;
    }

    @Override
    public void renderNanoVG(long vg, NVGColor col, NVGPaint paint, float mouseX, float mouseY, int fontColor, int accentColor) {
        boolean hovered = isHovered(mouseX, mouseY);
        NumberSetting ns = getSetting();

        if (hovered || dragging) {
            NvgUtil.setColor(col, GuiTheme.current().subHover);
            NvgUtil.fillRounded(vg, col, x, y, width, height, GuiTheme.radius());
        }

        String valStr = (ns.getIncrement() % 1.0 == 0)
                ? String.valueOf(ns.getValueInt())
                : String.format("%.1f", ns.getValue());
        NvgUtil.setColor(col, fontColor | 0xFF000000);
        NvgUtil.drawText(vg, col, ns.getName(), x + 10f, y + 2.0f, 9.0f, NvgUtil.ALIGN_LEFT_TOP);
        NvgUtil.setColor(col, accentColor | 0xFF000000);
        NvgUtil.drawText(vg, col, valStr, x + width - 8f, y + 2.0f, 9.0f, NvgUtil.ALIGN_RIGHT_TOP);

        // Track line
        float trackX = x + 10f;
        float trackW = width - 20f;
        float trackY = y + 13f;
        float trackH = 2f;

        double min = ns.getMin();
        double max = ns.getMax();
        double val = ns.getValue();
        double pct = Math.max(0.0, Math.min(1.0, (val - min) / (max - min)));
        float fillW = (float) Math.max(1.0, trackW * pct);

        NvgUtil.setColor(col, GuiTheme.current().sliderTrack);
        NvgUtil.fillRect(vg, col, trackX, trackY, trackW, trackH);

        NvgUtil.setColor(col, accentColor | 0xFF000000);
        NvgUtil.fillRect(vg, col, trackX, trackY, fillW, trackH);

        // Thumb handle
        float handleW = 4f;
        float handleH = 4f;
        float handleX = trackX + fillW - handleW / 2f;
        float handleY = trackY + trackH / 2f - handleH / 2f;
        NvgUtil.setColor(col, fontColor | 0xFF000000);
        NvgUtil.fillRect(vg, col, handleX, handleY, handleW, handleH);
    }

    private void updateValue(float mouseX) {
        NumberSetting ns = getSetting();
        double pct = Math.max(0.0, Math.min(1.0, (mouseX - (x + 10f)) / (width - 20f)));
        double newVal = ns.getMin() + pct * (ns.getMax() - ns.getMin());
        ns.setValue(newVal);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (isHovered((float) event.x(), (float) event.y()) && event.buttonInfo().button() == 0) {
            dragging = true;
            updateValue((float) event.x());
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (event.buttonInfo().button() == 0) {
            dragging = false;
        }
        return false;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        if (dragging) {
            // Track the absolute mouse position — immune to accumulated-delta
            // semantics, so the slider follows the cursor exactly at any scale.
            updateValue((float) event.x());
            return true;
        }
        return false;
    }
}
