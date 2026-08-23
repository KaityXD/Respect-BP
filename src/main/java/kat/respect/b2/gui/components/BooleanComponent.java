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
        NvgUtil.drawText(vg, col, bs.getName(), x + 10f, y + 2.0f, 9.0f, NvgUtil.ALIGN_LEFT_TOP);

        // Sharp toggle box - accent fill + white check when enabled
        float boxW = 9f;
        float boxH = 9f;
        float boxX = x + width - boxW - 10f;
        float boxY = y + (height - boxH) / 2f;

        if (enabled) {
            NvgUtil.setColor(col, accentColor | 0xFF000000);
            NvgUtil.fillRect(vg, col, boxX, boxY, boxW, boxH);
            NvgUtil.setColor(col, 0xFFFFFFFF);
            NvgUtil.fillRect(vg, col, boxX + 2f, boxY + 2f, 5f, 5f);
        } else {
            NvgUtil.setColor(col, hovered ? 0x66FFFFFF : GuiTheme.current().boxBg);
            NvgUtil.strokeRect(vg, col, boxX, boxY, boxW, boxH, 1f);
        }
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
