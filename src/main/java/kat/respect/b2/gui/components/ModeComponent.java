package kat.respect.b2.gui.components;

import kat.respect.b2.gui.GuiTheme;
import kat.respect.b2.gui.NvgUtil;
import kat.respect.b2.gui.SettingComponent;
import kat.respect.b2.module.setting.EnumSetting;
import kat.respect.b2.module.setting.ModeSetting;
import kat.respect.b2.module.setting.Setting;
import net.minecraft.client.input.MouseButtonEvent;
import org.lwjgl.nanovg.NVGColor;
import org.lwjgl.nanovg.NVGPaint;

public class ModeComponent extends SettingComponent {

    public ModeComponent(Setting<?> setting, int x, int y, int width, int height) {
        super(setting, x, y, width, 15);
    }

    @Override
    public int getHeight() {
        return 15;
    }

    @Override
    public void renderNanoVG(long vg, NVGColor col, NVGPaint paint, float mouseX, float mouseY, int fontColor, int accentColor) {
        boolean hovered = isHovered(mouseX, mouseY);

        if (hovered) {
            NvgUtil.setColor(col, GuiTheme.current().subHover);
            NvgUtil.fillRounded(vg, col, x, y, width, height, GuiTheme.radius());
        }

        String name = setting.getName();
        String modeVal = "";
        if (setting instanceof ModeSetting ms) {
            modeVal = ms.getValue();
        } else if (setting instanceof EnumSetting<?> es) {
            modeVal = es.getValue().name();
        }

        // Name (indented left) - Font color
        NvgUtil.setColor(col, fontColor | 0xFF000000);
        NvgUtil.drawText(vg, col, name, x + 10f, y + 2.0f, 9.0f, NvgUtil.ALIGN_LEFT_TOP);

        // Value text (right-aligned in Accent color)
        NvgUtil.setColor(col, accentColor | 0xFF000000);
        NvgUtil.drawText(vg, col, modeVal, x + width - 8f, y + 2.0f, 9.0f, NvgUtil.ALIGN_RIGHT_TOP);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (isHovered((float) event.x(), (float) event.y())) {
            int btn = event.buttonInfo().button();
            if (setting instanceof ModeSetting ms) {
                if (btn == 0) {
                    ms.cycle();
                } else if (btn == 1) {
                    ms.cycleBack();
                }
                return true;
            } else if (setting instanceof EnumSetting<?> es) {
                if (btn == 0) {
                    es.cycle();
                }
                return true;
            }
        }
        return false;
    }
}
