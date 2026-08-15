package kat.respect.b2.gui;

import kat.respect.b2.gui.components.*;
import kat.respect.b2.module.Module;
import kat.respect.b2.bridge.ClickGuiSettings;
import kat.respect.b2.module.setting.*;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import org.lwjgl.nanovg.NVGColor;
import org.lwjgl.nanovg.NVGPaint;
import org.lwjgl.nanovg.NanoVG;

import java.util.ArrayList;
import java.util.List;

public class ModuleButton {
    private final Module module;
    private boolean expanded = false;
    private final List<SettingComponent> settingComponents = new ArrayList<>();

    private final KeySetting moduleKeySetting;
    private final KeyComponent moduleKeybindComponent;

    public ModuleButton(Module module) {
        this.module = module;

        int rh = getRowHeight();
        for (Setting<?> setting : module.getSettings()) {
            if (setting instanceof BooleanSetting bs) {
                settingComponents.add(new BooleanComponent(bs, 0, 0, 0, rh));
            } else if (setting instanceof NumberSetting ns) {
                settingComponents.add(new NumberComponent(ns, 0, 0, 0, rh));
            } else if (setting instanceof ModeSetting ms) {
                settingComponents.add(new ModeComponent(ms, 0, 0, 0, rh));
            } else if (setting instanceof EnumSetting<?> es) {
                settingComponents.add(new ModeComponent(es, 0, 0, 0, rh));
            } else if (setting instanceof ColorSetting cs) {
                settingComponents.add(new ColorPickerComponent(cs, 0, 0, 0, rh));
            } else if (setting instanceof KeySetting ks) {
                settingComponents.add(new KeyComponent(ks, 0, 0, 0, rh));
            } else if (setting instanceof StringSetting ss) {
                settingComponents.add(new StringComponent(ss, 0, 0, 0, rh));
            } else if (setting instanceof RangeSetting rs) {
                settingComponents.add(new RangeComponent(rs, 0, 0, 0, 24));
            }
        }

        this.moduleKeySetting = new KeySetting("Keybind", module.getKey()) {
            @Override
            public Integer getValue() {
                return module.getKey();
            }

            @Override
            public void setValue(Integer value) {
                module.setKey(value);
            }
        };
        moduleKeybindComponent = new KeyComponent(moduleKeySetting, 0, 0, 0, rh);
    }

    public Module getModule() {
        return module;
    }

    public boolean isExpanded() {
        return expanded;
    }

    public void setExpanded(boolean expanded) {
        this.expanded = expanded;
    }

    public int getRowHeight() {
        String mMode = ClickGuiSettings.moduleHeight.getValue();
        if ("Slim (14px)".equals(mMode)) return 14;
        if ("Tall (18px)".equals(mMode)) return 18;
        return 16;
    }

    public int getHeight() {
        int rh = getRowHeight();
        if (!expanded) return rh;
        int h = rh;
        for (SettingComponent sc : settingComponents) {
            if (sc.getSetting().isVisible()) {
                h += sc.getHeight();
            }
        }
        h += moduleKeybindComponent.getHeight();
        return h;
    }

    public boolean isHeaderHovered(int mouseX, int mouseY, int x, int y, int width) {
        return mouseX >= x && mouseX <= x + width && mouseY >= y && mouseY <= y + getRowHeight();
    }

    public void renderNanoVG(long vg, NVGColor col, NVGPaint paint, float mouseX, float mouseY, int x, int y, int width, int fontColor, int accentColor) {
        int rowH = getRowHeight();
        boolean hovered = isHeaderHovered((int) mouseX, (int) mouseY, x, y, width);
        boolean enabled = module.isEnabled();

        // Row background
        GuiTheme theme = GuiTheme.current();
        NvgUtil.setColor(col, hovered ? theme.rowHover : theme.rowBg);
        NvgUtil.fillRect(vg, col, x, y, width, rowH);

        float fontSize = rowH >= 18 ? 10.5f : (rowH >= 16 ? 10.0f : 9.5f);
        float textOffsetY = (rowH - fontSize) / 2f - 0.5f;

        // Module text: accentColor when enabled, fontColor/off-white when disabled
        if (enabled) {
            NvgUtil.setColor(col, accentColor | 0xFF000000);
            NvgUtil.drawText(vg, col, module.getName(), x + 5f, y + textOffsetY, fontSize, NvgUtil.ALIGN_LEFT_TOP);
        } else {
            NvgUtil.setColor(col, hovered ? (fontColor | 0xFF000000) : theme.dimText);
            NvgUtil.drawText(vg, col, module.getName(), x + 5f, y + textOffsetY, fontSize, NvgUtil.ALIGN_LEFT_TOP);
        }

        // Expanded settings components rendering
        if (expanded) {
            int currentY = y + rowH;
            int childIndent = 6;
            int childWidth = width - childIndent;

            for (SettingComponent sc : settingComponents) {
                if (sc.getSetting().isVisible()) {
                    int childH = sc.getHeight();
                    sc.setPosition(x + childIndent, currentY, childWidth);
                    sc.renderNanoVG(vg, col, paint, mouseX, mouseY, fontColor, accentColor);
                    currentY += childH;
                }
            }

            int keyH = moduleKeybindComponent.getHeight();
            moduleKeybindComponent.setPosition(x + childIndent, currentY, childWidth);
            moduleKeybindComponent.renderNanoVG(vg, col, paint, mouseX, mouseY, fontColor, accentColor);
        }
    }

    public boolean mouseClicked(MouseButtonEvent event, int x, int y, int width, float visibleBottom) {
        int mouseX = (int) event.x();
        int mouseY = (int) event.y();
        int btn = event.buttonInfo().button();

        if (isHeaderHovered(mouseX, mouseY, x, y, width)) {
            if (btn == 0) { // Left Click -> Toggle Module
                module.toggle();
                return true;
            } else if (btn == 1) { // Right Click -> Expand/Collapse Settings
                expanded = !expanded;
                return true;
            }
        }

        if (expanded) {
            int currentY = y + getRowHeight();
            int childIndent = 6;
            int childWidth = width - childIndent;

            for (SettingComponent sc : settingComponents) {
                if (sc.getSetting().isVisible()) {
                    sc.setPosition(x + childIndent, currentY, childWidth);
                    // clipped out of view — ignore, so the panel below gets the click
                    if (currentY < visibleBottom && sc.mouseClicked(event, false)) return true;
                    currentY += sc.getHeight();
                }
            }

            moduleKeybindComponent.setPosition(x + childIndent, currentY, childWidth);
            if (currentY < visibleBottom && moduleKeybindComponent.mouseClicked(event, false)) return true;
        }

        return false;
    }

    public void mouseReleased(MouseButtonEvent event, int x, int y, int width) {
        if (expanded) {
            int currentY = y + getRowHeight();
            int childIndent = 6;
            int childWidth = width - childIndent;

            for (SettingComponent sc : settingComponents) {
                if (sc.getSetting().isVisible()) {
                    sc.setPosition(x + childIndent, currentY, childWidth);
                    sc.mouseReleased(event);
                    currentY += sc.getHeight();
                }
            }

            moduleKeybindComponent.setPosition(x + childIndent, currentY, childWidth);
            moduleKeybindComponent.mouseReleased(event);
        }
    }

    public boolean mouseDragged(MouseButtonEvent event, int x, int y, int width, double dragX, double dragY) {
        if (expanded) {
            int currentY = y + getRowHeight();
            int childIndent = 6;
            int childWidth = width - childIndent;

            for (SettingComponent sc : settingComponents) {
                if (sc.getSetting().isVisible()) {
                    sc.setPosition(x + childIndent, currentY, childWidth);
                    if (sc.mouseDragged(event, dragX, dragY)) return true;
                    currentY += sc.getHeight();
                }
            }

            moduleKeybindComponent.setPosition(x + childIndent, currentY, childWidth);
            if (moduleKeybindComponent.mouseDragged(event, dragX, dragY)) return true;
        }
        return false;
    }

    public boolean keyPressed(KeyEvent event) {
        if (expanded) {
            for (SettingComponent sc : settingComponents) {
                if (sc.getSetting().isVisible() && sc.keyPressed(event)) return true;
            }
            if (moduleKeybindComponent.keyPressed(event)) return true;
        }
        return false;
    }

    public boolean charTyped(CharacterEvent event) {
        if (expanded) {
            for (SettingComponent sc : settingComponents) {
                if (sc.getSetting().isVisible() && sc.charTyped(event)) return true;
            }
            if (moduleKeybindComponent.charTyped(event)) return true;
        }
        return false;
    }
}
