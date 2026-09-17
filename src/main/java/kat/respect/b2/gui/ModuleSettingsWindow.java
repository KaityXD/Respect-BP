package kat.respect.b2.gui;

import kat.respect.b2.gui.components.*;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.*;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;

import java.util.ArrayList;
import java.util.List;

public class ModuleSettingsWindow {
    private Module module;
    private final List<SettingComponent> settingComponents = new ArrayList<>();
    private KeyComponent moduleKeybindComponent;

    public void setModule(Module module) {
        this.module = module;
        this.settingComponents.clear();
        this.moduleKeybindComponent = null;

        if (module != null) {
            for (Setting<?> setting : module.getSettings()) {
                if (setting instanceof BooleanSetting bs) {
                    settingComponents.add(new BooleanComponent(bs, 0, 0, 0, 15));
                } else if (setting instanceof NumberSetting ns) {
                    settingComponents.add(new NumberComponent(ns, 0, 0, 0, 18));
                } else if (setting instanceof ModeSetting ms) {
                    settingComponents.add(new ModeComponent(ms, 0, 0, 0, 15));
                } else if (setting instanceof EnumSetting<?> es) {
                    settingComponents.add(new ModeComponent(es, 0, 0, 0, 15));
                } else if (setting instanceof ColorSetting cs) {
                    settingComponents.add(new ColorPickerComponent(cs, 0, 0, 0, 108));
                } else if (setting instanceof KeySetting ks) {
                    settingComponents.add(new KeyComponent(ks, 0, 0, 0, 15));
                } else if (setting instanceof StringSetting ss) {
                    settingComponents.add(new StringComponent(ss, 0, 0, 0, 20));
                } else if (setting instanceof RangeSetting rs) {
                    settingComponents.add(new RangeComponent(rs, 0, 0, 0, 24));
                }
            }

            KeySetting keySetting = new KeySetting("Keybind", module.getKey()) {
                @Override
                public Integer getValue() {
                    return module.getKey();
                }

                @Override
                public void setValue(Integer value) {
                    module.setKey(value);
                }
            };
            moduleKeybindComponent = new KeyComponent(keySetting, 0, 0, 0, 15);
        }
    }

    public Module getModule() {
        return module;
    }

    public float getHeight() {
        if (module == null) return 0;
        float headerH = 22f;
        float subHeaderH = 16f;
        float h = headerH + subHeaderH + 4f;

        if (moduleKeybindComponent != null) {
            h += moduleKeybindComponent.getHeight();
        }

        for (SettingComponent sc : settingComponents) {
            if (sc.getSetting().isVisible()) {
                h += sc.getHeight();
            }
        }
        return h;
    }

    public void render(float mouseX, float mouseY, float windowX, float windowY, float windowW, int headerColor, int fontColor, int accentColor) {
        if (module == null) return;

        float headerH = 22f;
        float subHeaderH = 16f;
        float currentY = windowY;

        NvgUtil.fillRect(windowX, currentY, windowW, headerH, 0xFF1C1C1C);
        NvgUtil.fillRect(windowX, currentY, windowW, 1.5f, accentColor | 0xFF000000);

        NvgUtil.drawText(module.getName(), windowX + 8f, currentY + 5f, 10.5f, fontColor | 0xFF000000, NvgUtil.ALIGN_LEFT_TOP);

        currentY += headerH;

        NvgUtil.fillRect(windowX, currentY, windowW, subHeaderH, 0xFF181818);
        NvgUtil.drawText("— Settings —", windowX + windowW / 2f, currentY + 3.5f, 9.5f, 0xFF7A7A7A, NvgUtil.ALIGN_CENTER_TOP);
        currentY += subHeaderH + 2f;

        if (moduleKeybindComponent != null) {
            ((KeySetting) moduleKeybindComponent.getSetting()).setValue(module.getKey());
            moduleKeybindComponent.setPosition((int) windowX, (int) currentY, (int) windowW);
            moduleKeybindComponent.render(mouseX, mouseY, fontColor, accentColor);
            currentY += moduleKeybindComponent.getHeight();
        }

        for (SettingComponent sc : settingComponents) {
            if (!sc.getSetting().isVisible()) continue;
            sc.setPosition((int) windowX, (int) currentY, (int) windowW);
            sc.render(mouseX, mouseY, fontColor, accentColor);
            currentY += sc.getHeight();
        }
    }

    public boolean mouseClicked(MouseButtonEvent event, float windowX, float windowY, float windowW) {
        if (module == null) return false;
        int clickX = (int) event.x();
        int clickY = (int) event.y();

        float headerH = 22f;
        float subHeaderH = 16f;
        float currentY = windowY + headerH + subHeaderH + 2f;

        if (moduleKeybindComponent != null) {
            moduleKeybindComponent.setPosition((int) windowX, (int) currentY, (int) windowW);
            if (moduleKeybindComponent.mouseClicked(event, false)) return true;
            currentY += moduleKeybindComponent.getHeight();
        }

        for (SettingComponent sc : settingComponents) {
            if (!sc.getSetting().isVisible()) continue;
            sc.setPosition((int) windowX, (int) currentY, (int) windowW);
            if (sc.mouseClicked(event, false)) return true;
            currentY += sc.getHeight();
        }

        return clickX >= windowX && clickX <= windowX + windowW && clickY >= windowY && clickY <= windowY + getHeight();
    }

    public boolean mouseReleased(MouseButtonEvent event) {
        if (moduleKeybindComponent != null) moduleKeybindComponent.mouseReleased(event);
        for (SettingComponent sc : settingComponents) {
            if (sc.getSetting().isVisible()) sc.mouseReleased(event);
        }
        return false;
    }

    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        if (moduleKeybindComponent != null && moduleKeybindComponent.mouseDragged(event, dragX, dragY)) return true;
        for (SettingComponent sc : settingComponents) {
            if (sc.getSetting().isVisible() && sc.mouseDragged(event, dragX, dragY)) return true;
        }
        return false;
    }

    public boolean keyPressed(KeyEvent event) {
        if (moduleKeybindComponent != null && moduleKeybindComponent.keyPressed(event)) return true;
        for (SettingComponent sc : settingComponents) {
            if (sc.getSetting().isVisible() && sc.keyPressed(event)) return true;
        }
        return false;
    }

    public boolean charTyped(CharacterEvent event) {
        if (moduleKeybindComponent != null && moduleKeybindComponent.charTyped(event)) return true;
        for (SettingComponent sc : settingComponents) {
            if (sc.getSetting().isVisible() && sc.charTyped(event)) return true;
        }
        return false;
    }
}
