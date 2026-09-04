package kat.respect.b2.gui.entity;

import kat.respect.b2.gui.GuiTheme;
import kat.respect.b2.gui.NvgUtil;
import kat.respect.b2.module.Module;
import net.minecraft.client.input.MouseButtonEvent;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.nanovg.NVGColor;
import org.lwjgl.nanovg.NVGPaint;

import java.util.function.Consumer;

/**
 * Modern 2-column module card widget.
 * Displays module title, description, keybind badge, and settings hint.
 * Features glowing border, active accent indicator bar, and smooth tint when enabled.
 */
public class UIModuleCard extends UIEntity {

    private final Module module;
    private Consumer<Module> openSettingsListener;

    private String cachedTruncatedDesc = "";
    private String lastDescInput = "";
    private float lastDescW = -1;

    public UIModuleCard(Module module) {
        this.module = module;
        this.height = 46f;
        this.radius = 8f;
    }

    public Module getModule() {
        return module;
    }

    public UIModuleCard onOpenSettings(Consumer<Module> listener) {
        this.openSettingsListener = listener;
        return this;
    }

    @Override
    protected void renderSelf(long vg, NVGColor col, NVGPaint paint, float mouseX, float mouseY) {
        boolean enabled = module.isEnabled();
        float activeP = anim("active", enabled ? 1.0f : 0.0f, 14.0f);
        float hoverP = anim("hover", hovered ? 1.0f : 0.0f, 14.0f);

        GuiTheme theme = GuiTheme.current();
        int accentColor = theme.accentColor | 0xFF000000;

        // Card background: Idle #171524, Active #1E1835, Hover brightened
        int idleBg = NvgUtil.lerpColor(0xFF171524, 0xFF1D1B2D, hoverP);
        int activeBg = NvgUtil.lerpColor(0xFF1E1835, 0xFF281F47, hoverP);
        int curBg = NvgUtil.lerpColor(idleBg, activeBg, activeP);

        NvgUtil.setColor(col, curBg);
        NvgUtil.fillRounded(vg, col, x, y, width, height, radius);

        // Inset border so it stays strictly within the card bounding box
        int idleBorder = NvgUtil.lerpColor(0x18FFFFFF, 0x35FFFFFF, hoverP);
        int activeBorder = NvgUtil.withAlpha(accentColor, Math.round(180 + 75 * hoverP));
        int curBorder = NvgUtil.lerpColor(idleBorder, activeBorder, activeP);

        NvgUtil.setColor(col, curBorder);
        NvgUtil.strokeRounded(vg, col, x + 0.5f, y + 0.5f, width - 1f, height - 1f, radius, 1.0f);

        // Sleek left accent indicator bar when active
        if (activeP > 0.01f) {
            float barH = 16f * activeP;
            float barY = y + (height - barH) * 0.5f;
            NvgUtil.setColor(col, accentColor, activeP * 0.95f);
            NvgUtil.fillRounded(vg, col, x + 3.5f, barY, 2.5f, barH, 1.25f);
        }

        // Right side indicators (settings chevron and keybind badge)
        float rightEdge = x + width - 12f;

        // Settings chevron hint on the right edge if module has settings
        boolean hasSettings = !module.getSettings().isEmpty();
        if (hasSettings) {
            int chevronCol = NvgUtil.lerpColor(0x40FFFFFF, 0x90FFFFFF, hoverP);
            chevronCol = NvgUtil.lerpColor(chevronCol, accentColor, activeP * 0.5f);
            NvgUtil.setColor(col, chevronCol);
            NvgUtil.drawChevronRight(vg, col, rightEdge - 2f, y + height * 0.5f, 2.5f);
            rightEdge -= 14f;
        }

        // Keybind badge if module has a key assigned
        if (module.getKey() > 0) {
            String keyName = UIKeybind.getKeyName(module.getKey());
            float keyW = NvgUtil.textWidth(vg, keyName, 8f) + 8f;
            float keyH = 14f;
            float keyX = rightEdge - keyW;
            float keyY = y + (height - keyH) * 0.5f;

            NvgUtil.setColor(col, 0x18FFFFFF);
            NvgUtil.fillRounded(vg, col, keyX, keyY, keyW, keyH, 3f);
            NvgUtil.setColor(col, 0x75FFFFFF);
            NvgUtil.drawText(vg, col, keyName, keyX + keyW * 0.5f, keyY + 3f, 8f, NvgUtil.ALIGN_CENTER_TOP);
            rightEdge -= keyW + 6f;
        }

        // Left side text: Name + Description
        float textX = x + 12f;
        float nameY = y + 9.5f;
        float descY = y + 25f;
        float maxTextW = Math.max(20f, rightEdge - textX);

        // Module Name: White when idle, vibrant accent when enabled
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
            if (btn == 0) { // Left click -> toggle module
                module.toggle();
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
