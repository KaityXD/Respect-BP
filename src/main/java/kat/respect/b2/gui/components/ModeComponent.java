package kat.respect.b2.gui.components;

import kat.respect.b2.gui.GuiTheme;
import kat.respect.b2.gui.NvgUtil;
import kat.respect.b2.gui.SettingComponent;
import kat.respect.b2.module.setting.EnumSetting;
import kat.respect.b2.module.setting.ModeSetting;
import kat.respect.b2.module.setting.Setting;
import net.minecraft.client.input.MouseButtonEvent;

public class ModeComponent extends SettingComponent {

    public ModeComponent(Setting<?> setting, int x, int y, int width, int height) {
        super(setting, x, y, width, 15);
    }

    private String getModeValue() {
        if (setting instanceof ModeSetting ms) {
            return ms.getValue();
        } else if (setting instanceof EnumSetting<?> es) {
            return es.getValue().name();
        }
        return "";
    }

    private boolean isMultiLine() {
        String name = setting.getName();
        String modeVal = getModeValue();
        float approxNameW = name.length() * 5.4f;
        float approxValW = modeVal.length() * 5.2f + 16f;
        return (approxNameW + approxValW + 24f > width);
    }

    @Override
    public int getHeight() {
        return isMultiLine() ? 24 : 15;
    }

    @Override
    public void render(float mouseX, float mouseY, int fontColor, int accentColor) {
        boolean hovered = isHovered(mouseX, mouseY);
        int currentH = getHeight();

        if (hovered) {
            NvgUtil.fillRounded(x, y, width, currentH, GuiTheme.radius(), GuiTheme.current().subHover);
        }

        String name = setting.getName();
        String modeVal = getModeValue();

        float textW = NvgUtil.textWidth(modeVal, 8.5f);
        float pillW = Math.max(34f, textW + 14f);
        float pillH = 11.5f;

        if (currentH >= 22) {
            // Two-line layout: Label on top row, Mode pill on bottom row
            NvgUtil.drawText(name, x + 10f, y + 2.0f, 9.0f, fontColor | 0xFF000000, NvgUtil.ALIGN_LEFT_TOP);

            float pillX = x + width - pillW - 8f;
            float pillY = y + 11.5f;

            NvgUtil.fillRounded(pillX, pillY, pillW, pillH, 3f, 0xFF222033);
            NvgUtil.strokeRounded(pillX - 0.5f, pillY - 0.5f, pillW + 1f, pillH + 1f, 3f, 1f, 0x18FFFFFF);

            NvgUtil.drawText(modeVal, pillX + 4f, pillY + 1.5f, 8.5f, accentColor | 0xFF000000, NvgUtil.ALIGN_LEFT_TOP);
            NvgUtil.drawChevronDown(pillX + pillW - 5f, pillY + pillH * 0.5f, 2f, 0x60FFFFFF);
        } else {
            // Single-line layout: Label on left, Mode pill on right
            NvgUtil.drawText(name, x + 10f, y + 2.5f, 9.0f, fontColor | 0xFF000000, NvgUtil.ALIGN_LEFT_TOP);

            float pillX = x + width - pillW - 8f;
            float pillY = y + (currentH - pillH) * 0.5f;

            NvgUtil.fillRounded(pillX, pillY, pillW, pillH, 3f, 0xFF222033);
            NvgUtil.strokeRounded(pillX - 0.5f, pillY - 0.5f, pillW + 1f, pillH + 1f, 3f, 1f, 0x18FFFFFF);

            NvgUtil.drawText(modeVal, pillX + 4f, pillY + 1.5f, 8.5f, accentColor | 0xFF000000, NvgUtil.ALIGN_LEFT_TOP);
            NvgUtil.drawChevronDown(pillX + pillW - 5f, pillY + pillH * 0.5f, 2f, 0x60FFFFFF);
        }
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
