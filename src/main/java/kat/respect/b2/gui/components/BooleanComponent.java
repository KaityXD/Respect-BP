package kat.respect.b2.gui.components;

import kat.respect.b2.gui.GuiTheme;
import kat.respect.b2.gui.NvgUtil;
import kat.respect.b2.gui.SettingComponent;
import kat.respect.b2.module.setting.BooleanSetting;
import net.minecraft.client.input.MouseButtonEvent;
import org.lwjgl.nanovg.NVGColor;
import org.lwjgl.nanovg.NVGPaint;

public class BooleanComponent extends SettingComponent {

    public BooleanComponent(BooleanSetting setting, int x, int y, int width, int height) {
        super(setting, x, y, width, 15);
    }

    @Override
    public BooleanSetting getSetting() {
        return (BooleanSetting) super.getSetting();
    }

    @Override
    public int getHeight() {
        return 15;
    }

    private float animProgress = 0f;

    @Override
    public void renderNanoVG(long vg, NVGColor col, NVGPaint paint, float mouseX, float mouseY, int fontColor, int accentColor) {
        boolean hovered = isHovered(mouseX, mouseY);
        BooleanSetting bs = getSetting();
        boolean enabled = bs.getValue();

        // Sub-row background (hover only)
        if (hovered) {
            NvgUtil.setColor(col, GuiTheme.current().subHover);
            NvgUtil.fillRounded(vg, col, x, y, width, height, GuiTheme.radius());
        }

        // Name (indented) - Font color for text
        NvgUtil.setColor(col, enabled ? (accentColor | 0xFF000000) : (fontColor | 0xFF000000));
        NvgUtil.drawText(vg, col, bs.getName(), x + 10f, y + 2.5f, 9.0f, NvgUtil.ALIGN_LEFT_TOP);

        // Modern animated pill toggle switch
        float swW = 20f;
        float swH = 11f;
        float swX = x + width - swW - 8f;
        float swY = y + (height - swH) * 0.5f;
        float swR = swH * 0.5f;

        float dt = kat.respect.b2.gui.ClickGuiScreen.lastDt;
        float target = enabled ? 1.0f : 0.0f;
        animProgress += (target - animProgress) * (1.0f - (float) Math.exp(-16.0 * dt));
        if (Math.abs(target - animProgress) < 0.002f) animProgress = target;

        int trackColor = NvgUtil.lerpColor(0xFF282638, accentColor | 0xFF000000, animProgress);
        NvgUtil.setColor(col, trackColor);
        NvgUtil.fillRounded(vg, col, swX, swY, swW, swH, swR);

        int borderCol = NvgUtil.lerpColor(0x20FFFFFF, NvgUtil.withAlpha(accentColor | 0xFF000000, 0x88), animProgress);
        NvgUtil.setColor(col, borderCol);
        NvgUtil.strokeRounded(vg, col, swX - 0.5f, swY - 0.5f, swW + 1f, swH + 1f, swR, 1.0f);

        float knobPad = 1.5f;
        float knobD = swH - knobPad * 2f;
        float minKnobX = swX + knobPad;
        float maxKnobX = swX + swW - knobD - knobPad;
        float knobX = minKnobX + (maxKnobX - minKnobX) * animProgress;
        float knobY = swY + knobPad;
        float knobR = knobD * 0.5f;

        NvgUtil.setColor(col, 0xFFFFFFFF);
        NvgUtil.fillCircle(vg, col, knobX + knobR, knobY + knobR, knobR);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (isHovered((float) event.x(), (float) event.y()) && event.buttonInfo().button() == 0) {
            getSetting().toggle();
            return true;
        }
        return false;
    }
}
