package kat.respect.b2.gui.entity;

import kat.respect.b2.gui.GuiTheme;
import kat.respect.b2.gui.NvgUtil;
import kat.respect.b2.module.Module;
import net.minecraft.client.input.MouseButtonEvent;
import org.lwjgl.nanovg.NVGColor;
import org.lwjgl.nanovg.NVGPaint;

import java.util.function.Consumer;

/**
 * Modern 2-column module card widget matching AtlasClient v2.
 * Displays module title, truncated description, and right-aligned iOS toggle switch.
 * Features glowing purple border and active tint when enabled.
 */
public class UIModuleCard extends UIEntity {

    private final Module module;
    private final UISwitch toggleSwitch;
    private Consumer<Module> openSettingsListener;

    private String cachedTruncatedDesc = "";
    private String lastDescInput = "";
    private float lastDescW = -1;

    public UIModuleCard(Module module) {
        this.module = module;
        this.height = 50f;
        this.radius = 8f;

        this.toggleSwitch = new UISwitch(module.isEnabled());
        this.toggleSwitch.onToggle(checked -> {
            if (module.isEnabled() != checked) {
                module.toggle();
            }
        });
        add(toggleSwitch);
    }

    public Module getModule() {
        return module;
    }

    public UIModuleCard onOpenSettings(Consumer<Module> listener) {
        this.openSettingsListener = listener;
        return this;
    }

    @Override
    public void layout() {
        if (!visible) return;
        super.layout();

        // Position switch on the right edge
        float switchW = toggleSwitch.getWidth();
        float switchH = toggleSwitch.getHeight();
        toggleSwitch.setX(x + width - switchW - 14f);
        toggleSwitch.setY(y + (height - switchH) * 0.5f);
        toggleSwitch.setChecked(module.isEnabled());
    }

    @Override
    protected void renderSelf(long vg, NVGColor col, NVGPaint paint, float mouseX, float mouseY) {
        boolean enabled = module.isEnabled();
        float activeP = anim("active", enabled ? 1.0f : 0.0f, 14.0f);
        float hoverP = anim("hover", hovered ? 1.0f : 0.0f, 14.0f);

        GuiTheme theme = GuiTheme.current();
        int accentColor = theme.accentColor | 0xFF000000;

        // Card background: Idle #171524, Active #1F1938, Hover brightened
        int idleBg = NvgUtil.lerpColor(0xFF171524, 0xFF1D1B2D, hoverP);
        int activeBg = NvgUtil.lerpColor(0xFF1F1938, 0xFF261F47, hoverP);
        int curBg = NvgUtil.lerpColor(idleBg, activeBg, activeP);

        NvgUtil.setColor(col, curBg);
        NvgUtil.fillRounded(vg, col, x, y, width, height, radius);

        // Card border: Idle 0x14FFFFFF, Active glowing accent
        int idleBorder = NvgUtil.lerpColor(0x14FFFFFF, 0x30FFFFFF, hoverP);
        int activeBorder = NvgUtil.withAlpha(accentColor, Math.round(180 + 75 * hoverP));
        int curBorder = NvgUtil.lerpColor(idleBorder, activeBorder, activeP);

        NvgUtil.setColor(col, curBorder);
        NvgUtil.strokeRounded(vg, col, x - 0.5f, y - 0.5f, width + 1f, height + 1f, radius, 1.0f);

        // Left side text: Name + Description
        float textX = x + 12f;
        float nameY = y + 10f;
        float descY = y + 27f;
        float maxTextW = Math.max(20f, width - 68f);

        // Module Name: White when idle, vibrant lavender/accent when enabled
        int idleNameCol = NvgUtil.lerpColor(0xFFF1F5F9, 0xFFFFFFFF, hoverP);
        int activeNameCol = NvgUtil.brighten(accentColor, 0.25f);
        int nameColor = NvgUtil.lerpColor(idleNameCol, activeNameCol, activeP);

        NvgUtil.setColor(col, nameColor);
        NvgUtil.drawText(vg, col, module.getName(), textX, nameY, 11f, NvgUtil.ALIGN_LEFT_TOP);

        // Module Description: Muted slate, truncated with ellipsis if exceeding maxTextW
        String desc = module.getDescription();
        if (desc != null && !desc.isEmpty()) {
            if (!desc.equals(lastDescInput) || Math.abs(maxTextW - lastDescW) > 1.0f) {
                lastDescInput = desc;
                lastDescW = maxTextW;
                float currentW = NvgUtil.textWidth(vg, desc, 8.5f);
                if (currentW > maxTextW) {
                    String el = "...";
                    float elW = NvgUtil.textWidth(vg, el, 8.5f);
                    StringBuilder sb = new StringBuilder();
                    for (int i = 0; i < desc.length(); i++) {
                        sb.append(desc.charAt(i));
                        if (NvgUtil.textWidth(vg, sb.toString(), 8.5f) + elW > maxTextW) {
                            if (sb.length() > 1) sb.setLength(sb.length() - 1);
                            sb.append(el);
                            break;
                        }
                    }
                    cachedTruncatedDesc = sb.toString();
                } else {
                    cachedTruncatedDesc = desc;
                }
            }

            int descCol = NvgUtil.lerpColor(0xFF8E8D9F, 0xFFA09EB5, hoverP);
            NvgUtil.setColor(col, descCol);
            NvgUtil.drawText(vg, col, cachedTruncatedDesc, textX, descY, 8.5f, NvgUtil.ALIGN_LEFT_TOP);
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event) {
        if (!visible || !enabled) return false;
        float mx = (float) event.x();
        float my = (float) event.y();
        int btn = event.buttonInfo().button();

        if (contains(mx, my)) {
            // Check if switch handled click directly
            if (toggleSwitch.contains(mx, my)) {
                return toggleSwitch.mouseClicked(event);
            }

            if (btn == 0) { // Left click -> toggle module
                module.toggle();
                toggleSwitch.setChecked(module.isEnabled());
                return true;
            } else if (btn == 1) { // Right click -> open settings
                if (openSettingsListener != null) {
                    openSettingsListener.accept(module);
                }
                return true;
            }
        }
        return false;
    }
}
