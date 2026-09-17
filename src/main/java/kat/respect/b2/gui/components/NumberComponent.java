package kat.respect.b2.gui.components;

import kat.respect.b2.gui.GuiTheme;
import kat.respect.b2.gui.NvgUtil;
import kat.respect.b2.gui.SettingComponent;
import kat.respect.b2.module.setting.NumberSetting;
import net.minecraft.client.input.MouseButtonEvent;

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
    public void render(float mouseX, float mouseY, int fontColor, int accentColor) {
        boolean hovered = isHovered(mouseX, mouseY);
        NumberSetting ns = getSetting();

        if (hovered || dragging) {
            NvgUtil.fillRounded(x, y, width, height, GuiTheme.radius(), GuiTheme.current().subHover);
        }

        String valStr = (ns.getIncrement() % 1.0 == 0)
                ? String.valueOf(ns.getValueInt())
                : String.format("%.1f", ns.getValue());
        NvgUtil.drawText(ns.getName(), x + 10f, y + 2.0f, 9.0f, fontColor | 0xFF000000, NvgUtil.ALIGN_LEFT_TOP);
        NvgUtil.drawText(valStr, x + width - 8f, y + 2.0f, 9.0f, accentColor | 0xFF000000, NvgUtil.ALIGN_RIGHT_TOP);

        float trackX = x + 10f;
        float trackW = width - 20f;
        float trackY = y + 12.5f;
        float trackH = 3.5f;
        float trackR = 1.75f;

        double min = ns.getMin();
        double max = ns.getMax();
        double val = ns.getValue();
        double pct = Math.max(0.0, Math.min(1.0, (val - min) / (max - min)));
        float fillW = (float) Math.max(0.0, trackW * pct);

        NvgUtil.fillRounded(trackX, trackY, trackW, trackH, trackR, 0xFF222033);

        if (fillW > 0) {
            NvgUtil.fillRounded(trackX, trackY, fillW, trackH, trackR, accentColor | 0xFF000000);
        }

        float knobCx = trackX + fillW;
        float knobCy = trackY + trackH * 0.5f;
        float knobR = (hovered || dragging) ? 5.0f : 4.0f;

        NvgUtil.fillCircle(knobCx, knobCy + 0.5f, knobR, 0x40000000);
        NvgUtil.fillCircle(knobCx, knobCy, knobR, 0xFFFFFFFF);
        NvgUtil.fillCircle(knobCx, knobCy, knobR * 0.45f, accentColor | 0xFF000000);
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
            updateValue((float) event.x());
            return true;
        }
        return false;
    }
}
