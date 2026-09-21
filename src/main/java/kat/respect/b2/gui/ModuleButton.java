package kat.respect.b2.gui;

import kat.respect.b2.bridge.ClickGuiSettings;
import kat.respect.b2.gui.components.*;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.*;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;

import java.util.ArrayList;
import java.util.List;

public class ModuleButton {
    private final Module module;
    private boolean expanded = false;
    private final List<SettingComponent> settingComponents = new ArrayList<>();

    private final KeySetting moduleKeySetting;
    private final KeyComponent moduleKeybindComponent;

    private float expandAnim = 0f;
    private float enableAnim = 0f;
    private long lastAnimTime = -1L;

    public ModuleButton(Module module) {
        this.module = module;
        this.enableAnim = module.isEnabled() ? 1f : 0f;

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
            } else if (setting instanceof RangeSetting rs) {
                settingComponents.add(new RangeComponent(rs, 0, 0, 0, rh));
            } else if (setting instanceof StringSetting ss) {
                settingComponents.add(new StringComponent(ss, 0, 0, 0, rh));
            } else if (setting instanceof KeySetting ks) {
                settingComponents.add(new KeyComponent(ks, 0, 0, 0, rh));
            }
        }

        this.moduleKeySetting = new KeySetting("Keybind", module.getKey()) {
            @Override
            public Integer getValue() {
                return module.getKey();
            }

            @Override
            public void setValue(Integer value) {
                super.setValue(value);
                module.setKey(value != null ? value : -1);
            }
        };
        this.moduleKeySetting.onChange(k -> module.setKey(this.moduleKeySetting.getValue()));
        this.moduleKeybindComponent = new KeyComponent(this.moduleKeySetting, 0, 0, 0, rh);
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

    private int getRowHeight() {
        if (ClickGuiSettings.moduleHeight != null) {
            String mMode = ClickGuiSettings.moduleHeight.getValue();
            if ("Slim (14px)".equals(mMode)) return 14;
            if ("Tall (18px)".equals(mMode)) return 18;
            return 16;
        }
        return 16;
    }

    public int fullHeight() {
        int h = getRowHeight();
        if (expanded) {
            for (SettingComponent sc : settingComponents) {
                if (sc.getSetting().isVisible()) {
                    h += sc.getHeight();
                }
            }
            h += moduleKeybindComponent.getHeight();
        }
        return h;
    }

    public int totalContentHeight() {
        int h = getRowHeight();
        for (SettingComponent sc : settingComponents) {
            if (sc.getSetting().isVisible()) {
                h += sc.getHeight();
            }
        }
        h += moduleKeybindComponent.getHeight();
        return h;
    }

    public int animatedHeight() {
        int baseH = getRowHeight();
        if (!expanded && expandAnim <= 0.001f) return baseH;
        int fullContentH = totalContentHeight();
        int dropTotal = fullContentH - baseH;
        return baseH + Math.round(dropTotal * expandAnim);
    }

    public int getHeight() {
        int rowH = getRowHeight();
        if (!expanded && expandAnim <= 0f) {
            return rowH;
        }
        int full = fullHeight();
        return Math.round(rowH + (full - rowH) * expandAnim);
    }

    public void updateAnimations() {
        long now = System.currentTimeMillis();
        if (lastAnimTime < 0L) lastAnimTime = now;
        float dt = Math.min(0.1f, (now - lastAnimTime) / 1000f);
        lastAnimTime = now;

        float rate = 1f - (float) Math.exp(-14.0 * dt);

        float target = expanded ? 1f : 0f;
        expandAnim += (target - expandAnim) * rate;
        if (!expanded && (expandAnim < 0.005f || (fullHeight() - getRowHeight()) * expandAnim < 1.0f)) {
            expandAnim = 0f;
        } else if (expanded && 1f - expandAnim < 0.002f) {
            expandAnim = 1f;
        }

        float eTarget = module.isEnabled() ? 1f : 0f;
        enableAnim += (eTarget - enableAnim) * (1f - (float) Math.exp(-10.0 * dt));
        if (Math.abs(eTarget - enableAnim) < 0.003f) enableAnim = eTarget;
    }

    public boolean isHeaderHovered(int mouseX, int mouseY, int x, int y, int width) {
        return mouseX >= x && mouseX <= x + width && mouseY >= y && mouseY <= y + getRowHeight();
    }

    public void render(float mouseX, float mouseY, int x, int y, int width, int fontColor, int accentColor) {
        updateAnimations();

        int rowH = getRowHeight();
        boolean hovered = isHeaderHovered((int) mouseX, (int) mouseY, x, y, width);
        boolean enabled = module.isEnabled();

        GuiTheme theme = GuiTheme.current();
        float radius = GuiTheme.radius();

        if (hovered) {
            NvgUtil.fillRounded(x + 3f, y + 0.5f, width - 6f, rowH - 1f, radius, theme.rowHover);
        }

        if (enabled) {
            NvgUtil.fillRect(x + 3f, y + 2.5f, 2f, rowH - 5f, accentColor | 0xFF000000);
        }

        float fontSize = rowH >= 18 ? 10.5f : (rowH >= 16 ? 10.0f : 9.5f);
        float textOffsetY = (rowH - fontSize) / 2f - 0.5f;

        int idleText = hovered ? 0xFFFFFFFF : theme.dimText;
        int activeText = NvgUtil.brighten(accentColor | 0xFF000000, 0.2f);
        int textCol = NvgUtil.lerpColor(idleText, activeText, enableAnim);
        NvgUtil.drawText(module.getName(), x + 9f, y + textOffsetY, fontSize, textCol, NvgUtil.ALIGN_LEFT_TOP);

        if (!settingComponents.isEmpty()) {
            int chevColor = enabled ? (accentColor | 0xFF000000) : 0x70FFFFFF;
            if (expanded) {
                NvgUtil.drawChevronDown(x + width - 8f, y + rowH * 0.5f, 2.5f, chevColor);
            } else {
                NvgUtil.drawChevronRight(x + width - 8f, y + rowH * 0.5f, 2.5f, chevColor);
            }
        }

        float dropH = (fullHeight() - rowH) * expandAnim;
        if ((expanded || expandAnim > 0.001f) && dropH > 0.5f) {
            int childIndent = 6;
            int childWidth = width - childIndent;

            NvgUtil.save();
            NvgUtil.intersectScissor(x, y + rowH, width, dropH);

            NvgUtil.fillRect(x + 1f, y + rowH + 1f, 1.5f, Math.max(0f, dropH - 2f), NvgUtil.withAlpha(accentColor | 0xFF000000, 0x55));

            int currentY = y + rowH;
            for (SettingComponent sc : settingComponents) {
                if (sc.getSetting().isVisible()) {
                    int childH = sc.getHeight();
                    sc.setPosition(x + childIndent, currentY, childWidth);
                    sc.render(mouseX, mouseY, fontColor, accentColor);
                    currentY += childH;
                }
            }

            moduleKeybindComponent.setPosition(x + childIndent, currentY, childWidth);
            moduleKeybindComponent.render(mouseX, mouseY, fontColor, accentColor);

            NvgUtil.restore();
        }
    }

    public boolean mouseClicked(MouseButtonEvent event, int x, int y, int width, float visibleBottom) {
        int mouseX = (int) event.x();
        int mouseY = (int) event.y();
        int btn = event.buttonInfo().button();

        if (isHeaderHovered(mouseX, mouseY, x, y, width)) {
            if (btn == 0) {
                if ("ClickGUI".equalsIgnoreCase(module.getName())) {
                    expanded = !expanded;
                    return true;
                }
                module.toggle();
                return true;
            } else if (btn == 1) {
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
