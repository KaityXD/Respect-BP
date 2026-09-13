package kat.respect.b2.gui.components;

import kat.respect.b2.gui.GuiTheme;
import kat.respect.b2.gui.NvgUtil;
import kat.respect.b2.gui.SettingComponent;
import kat.respect.b2.module.setting.StringSetting;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.nanovg.NVGColor;
import org.lwjgl.nanovg.NVGPaint;

public class StringComponent extends SettingComponent {
    private boolean focused = false;

    public StringComponent(StringSetting setting, int x, int y, int width, int height) {
        super(setting, x, y, width, 20);
    }

    @Override
    public StringSetting getSetting() {
        return (StringSetting) super.getSetting();
    }

    @Override
    public int getHeight() {
        return 20;
    }

    @Override
    public void renderNanoVG(long vg, NVGColor col, NVGPaint paint, float mouseX, float mouseY, int fontColor, int accentColor) {
        boolean hovered = isHovered(mouseX, mouseY);
        StringSetting ss = getSetting();

        if (hovered || focused) {
            NvgUtil.setColor(col, GuiTheme.current().pickerBg);
            NvgUtil.fillRounded(vg, col, x, y, width, height, GuiTheme.radius());
        }

        NvgUtil.setColor(col, fontColor | 0xFF000000);
        NvgUtil.drawText(vg, col, ss.getName(), x + 14f, y + 4.5f, 9.5f, NvgUtil.ALIGN_LEFT_TOP);

        String text = ss.getValue() + (focused ? "_" : "");
        int valColor = focused ? 0xFFFFDD55 : (accentColor | 0xFF000000);
        NvgUtil.setColor(col, valColor);
        NvgUtil.drawText(vg, col, text, x + width - 10f, y + 4.5f, 9.5f, NvgUtil.ALIGN_RIGHT_TOP);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (isHovered((float) event.x(), (float) event.y()) && event.buttonInfo().button() == 0) {
            focused = !focused;
            return true;
        } else {
            focused = false;
        }
        return false;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (!focused) return false;
        StringSetting ss = getSetting();

        if (event.isPaste()) {
            String pasted = kat.respect.b2.gui.GuiClipboard.getSanitized(256);
            if (!pasted.isEmpty()) {
                ss.setValue(ss.getValue() + pasted);
            }
            return true;
        }
        if (event.isCopy() || event.isCut()) {
            if (!ss.getValue().isEmpty()) {
                kat.respect.b2.gui.GuiClipboard.set(ss.getValue());
            }
            if (event.isCut()) {
                ss.setValue("");
            }
            return true;
        }
        if (event.key() == GLFW.GLFW_KEY_BACKSPACE) {
            String cur = ss.getValue();
            if (!cur.isEmpty()) {
                ss.setValue(cur.substring(0, cur.length() - 1));
            }
            return true;
        } else if (event.key() == GLFW.GLFW_KEY_ENTER || event.key() == GLFW.GLFW_KEY_ESCAPE) {
            focused = false;
            return true;
        }
        return false;
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (focused && event.isAllowedChatCharacter()) {
            StringSetting ss = getSetting();
            ss.setValue(ss.getValue() + event.codepointAsString());
            return true;
        }
        return false;
    }
}
