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

    /** Smoothed 0..1 progress of the expanded settings (0 = collapsed, 1 = open). */
    private float expandAnim = 0f;
    /** Smoothed 0..1 colour blend for the enabled state. */
    private float enableAnim = 0f;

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

    private int fullHeight() {
        int h = getRowHeight();
        for (SettingComponent sc : settingComponents) {
            if (sc.getSetting().isVisible()) {
                h += sc.getHeight();
            }
        }
        h += moduleKeybindComponent.getHeight();
        return h;
    }

    /** Animated height — layouts below this button slide smoothly while expanding. */
    public int getHeight() {
        int rowH = getRowHeight();
        int full = fullHeight();
        return Math.round(rowH + (full - rowH) * expandAnim);
    }

    private void updateAnimations() {
        float dt = ClickGuiScreen.lastDt;
        float rate = 1f - (float) Math.exp(-14.0 * dt);

        float target = expanded ? 1f : 0f;
        expandAnim += (target - expandAnim) * rate;
        if (Math.abs(target - expandAnim) < 0.002f) expandAnim = target;

        float eTarget = module.isEnabled() ? 1f : 0f;
        enableAnim += (eTarget - enableAnim) * (1f - (float) Math.exp(-10.0 * dt));
        if (Math.abs(eTarget - enableAnim) < 0.003f) enableAnim = eTarget;
    }

    public boolean isHeaderHovered(int mouseX, int mouseY, int x, int y, int width) {
        return mouseX >= x && mouseX <= x + width && mouseY >= y && mouseY <= y + getRowHeight();
    }

    public void renderNanoVG(long vg, NVGColor col, NVGPaint paint, float mouseX, float mouseY, int x, int y, int width, int fontColor, int accentColor) {
        updateAnimations();

        int rowH = getRowHeight();
        boolean hovered = isHeaderHovered((int) mouseX, (int) mouseY, x, y, width);
        boolean enabled = module.isEnabled();

        GuiTheme theme = GuiTheme.current();
        float radius = GuiTheme.radius();

        // Row hover highlight — inset rounded pill so rows read as cards.
        if (hovered) {
            NvgUtil.setColor(col, theme.rowHover);
            NvgUtil.fillRounded(vg, col, x + 3f, y + 0.5f, width - 6f, rowH - 1f, radius);
        }

        // Enabled state: short accent bar on the left edge.
        if (enabled) {
            NvgUtil.setColor(col, accentColor | 0xFF000000);
            NvgUtil.fillRect(vg, col, x + 3f, y + 2.5f, 2f, rowH - 5f);
        }

        float fontSize = rowH >= 18 ? 10.5f : (rowH >= 16 ? 10.0f : 9.5f);
        float textOffsetY = (rowH - fontSize) / 2f - 0.5f;

        // Module text: smooth blend into accent color when enabled
        int idleText = hovered ? 0xFFFFFFFF : theme.dimText;
        int activeText = NvgUtil.brighten(accentColor | 0xFF000000, 0.2f);
        int textCol = NvgUtil.lerpColor(idleText, activeText, enableAnim);
        NvgUtil.setColor(col, textCol);
        NvgUtil.drawText(vg, col, module.getName(), x + 9f, y + textOffsetY, fontSize, NvgUtil.ALIGN_LEFT_TOP);

        // Sleek mini toggle switch on right
        float swW = 18f;
        float swH = 10f;
        float swX = x + width - swW - (!settingComponents.isEmpty() ? 15f : 6f);
        float swY = y + (rowH - swH) * 0.5f;
        float swR = swH * 0.5f;

        int trackColor = NvgUtil.lerpColor(0xFF252336, accentColor | 0xFF000000, enableAnim);
        NvgUtil.setColor(col, trackColor);
        NvgUtil.fillRounded(vg, col, swX, swY, swW, swH, swR);

        float knobPad = 1.2f;
        float knobD = swH - knobPad * 2f;
        float minKnobX = swX + knobPad;
        float maxKnobX = swX + swW - knobD - knobPad;
        float knobX = minKnobX + (maxKnobX - minKnobX) * enableAnim;
        float knobY = swY + knobPad;
        float knobR = knobD * 0.5f;

        NvgUtil.setColor(col, 0xFFFFFFFF);
        NvgUtil.fillCircle(vg, col, knobX + knobR, knobY + knobR, knobR);

        // Chevron hint on the far right when the module has settings
        if (!settingComponents.isEmpty()) {
            NvgUtil.setColor(col, enabled ? (accentColor | 0xFF000000) : 0x70FFFFFF);
            if (expanded) {
                NvgUtil.drawChevronDown(vg, col, x + width - 7f, y + rowH * 0.5f, 2.5f);
            } else {
                NvgUtil.drawChevronRight(vg, col, x + width - 7f, y + rowH * 0.5f, 2.5f);
            }
        }

        // Expanded settings (clipped to the animated height so it slides open).
        if (expanded || expandAnim > 0.001f) {
            int childIndent = 6;
            int childWidth = width - childIndent;

            NvgUtil.save(vg);
            float animH = rowH + (fullHeight() - rowH) * expandAnim;
            if (animH > rowH + 0.5f) {
                NvgUtil.intersectScissor(vg, x, y + rowH, width, animH - rowH);
            }

            // Accent guide line on the left of the settings block.
            NvgUtil.setColor(col, NvgUtil.withAlpha(accentColor | 0xFF000000, 0x55));
            NvgUtil.fillRect(vg, col, x + 1f, y + rowH + 1f, 1.5f, Math.max(0f, animH - rowH - 2f));

            int currentY = y + rowH;
            for (SettingComponent sc : settingComponents) {
                if (sc.getSetting().isVisible()) {
                    int childH = sc.getHeight();
                    sc.setPosition(x + childIndent, currentY, childWidth);
                    sc.renderNanoVG(vg, col, paint, mouseX, mouseY, fontColor, accentColor);
                    currentY += childH;
                }
            }

            moduleKeybindComponent.setPosition(x + childIndent, currentY, childWidth);
            moduleKeybindComponent.renderNanoVG(vg, col, paint, mouseX, mouseY, fontColor, accentColor);

            NvgUtil.restore(vg);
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
