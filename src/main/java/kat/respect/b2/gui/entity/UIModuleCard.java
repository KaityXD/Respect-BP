package kat.respect.b2.gui.entity;

import kat.respect.b2.gui.GuiTheme;
import kat.respect.b2.gui.NvgUtil;
import kat.respect.b2.module.Module;
import net.minecraft.client.input.MouseButtonEvent;

import java.util.function.Consumer;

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
    protected void renderSelf(float mouseX, float mouseY) {
        boolean enabled = module.isEnabled();
        float activeP = anim("active", enabled ? 1.0f : 0.0f, 22.0f);
        float hoverP = anim("hover", hovered ? 1.0f : 0.0f, 20.0f);

        GuiTheme theme = GuiTheme.current();
        int accentColor = theme.accentColor | 0xFF000000;

        int idleBg = NvgUtil.lerpColor(0xFF171524, 0xFF1D1B2D, hoverP);
        int activeBg = NvgUtil.lerpColor(0xFF1E1835, 0xFF281F47, hoverP);
        int curBg = NvgUtil.lerpColor(idleBg, activeBg, activeP);

        NvgUtil.fillRounded(x, y, width, height, radius, curBg);

        int idleBorder = NvgUtil.lerpColor(0x18FFFFFF, 0x35FFFFFF, hoverP);
        int activeBorder = NvgUtil.withAlpha(accentColor, Math.round(180 + 75 * hoverP));
        int curBorder = NvgUtil.lerpColor(idleBorder, activeBorder, activeP);

        NvgUtil.strokeRounded(x + 0.5f, y + 0.5f, width - 1f, height - 1f, radius, 1.0f, curBorder);

        if (activeP > 0.01f) {
            float barH = 16f * activeP;
            float barY = y + (height - barH) * 0.5f;
            int barCol = NvgUtil.withAlpha(accentColor, activeP * 0.95f);
            NvgUtil.fillRounded(x + 3.5f, barY, 2.5f, barH, 1.25f, barCol);
        }

        float rightEdge = x + width - 12f;

        boolean hasSettings = !module.getSettings().isEmpty();
        if (hasSettings) {
            int chevronCol = NvgUtil.lerpColor(0x40FFFFFF, 0x90FFFFFF, hoverP);
            chevronCol = NvgUtil.lerpColor(chevronCol, accentColor, activeP * 0.5f);
            NvgUtil.drawChevronRight(rightEdge - 2f, y + height * 0.5f, 2.5f, chevronCol);
            rightEdge -= 14f;
        }

        if (module.getKey() > 0) {
            String keyName = UIKeybind.getKeyName(module.getKey());
            float keyW = NvgUtil.textWidth(keyName, 8f) + 8f;
            float keyH = 14f;
            float keyX = rightEdge - keyW;
            float keyY = y + (height - keyH) * 0.5f;

            NvgUtil.fillRounded(keyX, keyY, keyW, keyH, 3f, 0x18FFFFFF);
            NvgUtil.drawText(keyName, keyX + keyW * 0.5f, keyY + 3f, 8f, 0x75FFFFFF, NvgUtil.ALIGN_CENTER_TOP);
            rightEdge -= keyW + 6f;
        }

        float textX = x + 12f;
        float nameY = y + 9.5f;
        float descY = y + 25f;
        float maxTextW = Math.max(20f, rightEdge - textX);

        int idleNameCol = NvgUtil.lerpColor(0xFFF1F5F9, 0xFFFFFFFF, hoverP);
        int activeNameCol = NvgUtil.brighten(accentColor, 0.25f);
        int nameColor = NvgUtil.lerpColor(idleNameCol, activeNameCol, activeP);

        NvgUtil.drawText(module.getName(), textX, nameY, 11f, nameColor, NvgUtil.ALIGN_LEFT_TOP);

        String desc = module.getDescription();
        if (desc != null && !desc.isEmpty()) {
            if (!desc.equals(lastDescInput) || Math.abs(maxTextW - lastDescW) > 1.0f) {
                lastDescInput = desc;
                lastDescW = maxTextW;
                float currentW = NvgUtil.textWidth(desc, 8.5f);
                if (currentW > maxTextW) {
                    String el = "...";
                    float elW = NvgUtil.textWidth(el, 8.5f);
                    StringBuilder sb = new StringBuilder();
                    for (int i = 0; i < desc.length(); i++) {
                        sb.append(desc.charAt(i));
                        if (NvgUtil.textWidth(sb.toString(), 8.5f) + elW > maxTextW) {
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
            NvgUtil.drawText(cachedTruncatedDesc, textX, descY, 8.5f, descCol, NvgUtil.ALIGN_LEFT_TOP);
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event) {
        if (!visible || !enabled) return false;
        float mx = (float) event.x();
        float my = (float) event.y();
        int btn = event.buttonInfo().button();

        if (contains(mx, my)) {
            if (btn == 0) {
                if ("ClickGUI".equalsIgnoreCase(module.getName())) {
                    if (openSettingsListener != null) {
                        openSettingsListener.accept(module);
                    }
                    return true;
                }
                module.toggle();
                return true;
            } else if (btn == 1) {
                if (openSettingsListener != null) {
                    openSettingsListener.accept(module);
                }
                return true;
            }
        }
        return false;
    }
}
