package kat.respect.b2.gui.entity;

import kat.respect.b2.gui.GuiTheme;
import kat.respect.b2.gui.NvgUtil;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.Setting;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import org.lwjgl.nanovg.NVGColor;
import org.lwjgl.nanovg.NVGPaint;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

public class UIModuleRow extends UIEntity {

    public static final float BASE_HEIGHT = 36f;

    private static final float SETTINGS_TOP = 4f;
    private static final float SETTINGS_BOTTOM = 8f;
    private static final float SETTINGS_INDENT = 10f;

    private static final float CHEVRON_INSET = 15f;
    private static final float TOGGLE_W = 26f;
    private static final float TOGGLE_H = 14f;

    private final Module module;
    private final UIContainer settings;

    private final List<UIEntity> settingEntities = new ArrayList<>();
    private final List<Setting<?>> settingSources = new ArrayList<>();

    private boolean built = false;
    private boolean expanded = false;
    private float expandAnim = 0f;
    private float settingsContentHeight = 0f;

    private Consumer<Boolean> expandListener;

    public UIModuleRow(Module module) {
        this.module = module;
        this.radius = 7f;
        this.clipToBounds = true;

        this.settings = UIContainer.column(6f);
        this.settings.visible(false);
        add(this.settings);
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

    public void onExpand(Consumer<Boolean> listener) {
        this.expandListener = listener;
    }

    private void toggleExpanded() {
        this.expanded = !this.expanded;
        if (expandListener != null) expandListener.accept(this.expanded);
    }

    private void buildSettings() {
        if (built) return;
        built = true;

        UIKeybind keybind = new UIKeybind("Keybind", module.getKey());
        keybind.onBind(module::setKey);
        keybind.fillWidth(true);
        addSettingEntity(null, keybind);

        for (Setting<?> setting : module.getSettings()) {
            UIEntity entity = UISettingFactory.createForSetting(setting);
            if (entity == null) continue;
            entity.fillWidth(true);
            addSettingEntity(setting, entity);
        }
    }

    private void addSettingEntity(Setting<?> source, UIEntity entity) {
        settingSources.add(source);
        settingEntities.add(entity);
        settings.add(entity);
    }

    private void refreshVisibility() {
        for (int i = 0; i < settingEntities.size(); i++) {
            Setting<?> source = settingSources.get(i);
            settingEntities.get(i).visible(source == null || source.isVisible());
        }
    }

    @Override
    public void layout() {
        if (!visible) return;
        if (!built) buildSettings();

        float expand = anim("expand", expanded ? 1f : 0f, 20f);
        expandAnim = expand;
        refreshVisibility();

        float innerW = Math.max(0f, width - SETTINGS_INDENT * 2f);
        settings.bounds(x + SETTINGS_INDENT, y + BASE_HEIGHT + SETTINGS_TOP, innerW, 0f);

        settings.visible(true);
        settings.layout();
        settingsContentHeight = settings.computeContentHeight();
        settings.visible(expand > 0.001f);

        float settingsH = SETTINGS_TOP + settingsContentHeight + SETTINGS_BOTTOM;
        height = BASE_HEIGHT + expand * settingsH;
    }

    @Override
    protected void renderSelf(long vg, NVGColor col, NVGPaint paint, float mouseX, float mouseY) {
        GuiTheme theme = GuiTheme.current();
        int accent = theme.accentColor | 0xFF000000;
        boolean enabled = module.isEnabled();

        float activeP = anim("active", enabled ? 1f : 0f, 14f);
        float hoverP = anim("hover", hovered ? 1f : 0f, 14f);
        float expand = expandAnim;

        int idleBg = NvgUtil.lerpColor(0xFF151320, 0xFF1B1929, hoverP);
        int activeBg = NvgUtil.lerpColor(0xFF1C1930, 0xFF262040, hoverP);
        int rowBg = NvgUtil.lerpColor(idleBg, activeBg, activeP);

        NvgUtil.setColor(col, rowBg);
        NvgUtil.fillRounded(vg, col, x, y, width, height, radius);

        int idleBorder = NvgUtil.lerpColor(0x14FFFFFF, 0x2EFFFFFF, hoverP);
        int activeBorder = NvgUtil.withAlpha(accent, Math.round(130 + 90 * activeP));
        int border = NvgUtil.lerpColor(idleBorder, activeBorder, activeP);
        NvgUtil.setColor(col, border);
        NvgUtil.strokeRounded(vg, col, x + 0.5f, y + 0.5f, width - 1f, height - 1f, radius, 1f);

        if (activeP > 0.01f) {
            float barH = 18f * activeP;
            NvgUtil.setColor(col, accent, activeP);
            NvgUtil.fillRounded(vg, col, x + 4.5f, y + (BASE_HEIGHT - barH) * 0.5f, 2.5f, barH, 1.25f);
        }

        if (expand > 0.01f) {
            NvgUtil.setColor(col, 0x0C000000, expand);
            NvgUtil.fillRounded(vg, col, x + 4f, y + BASE_HEIGHT, width - 8f,
                    Math.max(0f, height - BASE_HEIGHT - 4f), Math.max(0f, radius - 2f));
            NvgUtil.setColor(col, 0x14FFFFFF, expand);
            NvgUtil.drawLine(vg, col, x + 10f, y + BASE_HEIGHT, x + width - 10f, y + BASE_HEIGHT, 1f);
        }

        float centerY = y + BASE_HEIGHT * 0.5f;
        float chevronCx = x + width - CHEVRON_INSET;

        float toggleX = chevronCx - 18f - TOGGLE_W;
        drawToggle(vg, col, toggleX, centerY - TOGGLE_H * 0.5f, activeP, hoverP);

        float rightEdge = toggleX - 8f;
        if (module.getKey() > 0) {
            String keyName = UIKeybind.getKeyName(module.getKey());
            float keyW = Math.min(72f, NvgUtil.textWidth(vg, keyName, 8f) + 10f);
            float keyX = rightEdge - keyW;
            NvgUtil.setColor(col, 0x16FFFFFF);
            NvgUtil.fillRounded(vg, col, keyX, centerY - 7f, keyW, 14f, 3f);
            NvgUtil.setColor(col, 0x78FFFFFF);
            NvgUtil.drawText(vg, col, keyName, keyX + keyW * 0.5f, centerY - 4f, 8f, NvgUtil.ALIGN_CENTER_TOP);
            rightEdge = keyX - 8f;
        }

        float textX = x + 13f;
        float maxTextW = Math.max(24f, rightEdge - textX);

        String desc = module.getDescription();
        boolean hasDesc = desc != null && !desc.isEmpty();
        float nameY = hasDesc ? (y + 7.5f) : (centerY - 5f);
        int nameIdle = NvgUtil.lerpColor(0xFFF1F5F9, 0xFFFFFFFF, hoverP);
        int nameColor = NvgUtil.lerpColor(nameIdle, NvgUtil.brighten(accent, 0.2f), activeP);
        NvgUtil.setColor(col, nameColor);
        NvgUtil.drawText(vg, col, module.getName(), textX, nameY, 10.5f, NvgUtil.ALIGN_LEFT_TOP);

        if (hasDesc) {
            NvgUtil.setColor(col, 0xFF7C7A92);
            NvgUtil.drawText(vg, col, truncate(vg, desc, 8.2f, maxTextW), textX, y + 21f, 8.2f, NvgUtil.ALIGN_LEFT_TOP);
        }

        int chevronCol = NvgUtil.lerpColor(0x45FFFFFF, 0xAAFFFFFF, hoverP);
        if (expand < 1f) {
            NvgUtil.setColor(col, chevronCol, 1f - expand);
            NvgUtil.drawChevronRight(vg, col, chevronCx - 1f, centerY, 2.6f);
        }
        if (expand > 0f) {
            NvgUtil.setColor(col, chevronCol, expand);
            NvgUtil.drawChevronDown(vg, col, chevronCx, centerY - 1f, 2.6f);
        }
    }

    private void drawToggle(long vg, NVGColor col, float tx, float ty, float activeP, float hoverP) {
        int accent = GuiTheme.current().accentColor | 0xFF000000;
        int offBg = NvgUtil.lerpColor(0xFF2A2739, 0xFF34304A, hoverP);
        int track = NvgUtil.lerpColor(offBg, NvgUtil.brighten(accent, 0.1f), activeP);
        NvgUtil.setColor(col, track);
        NvgUtil.fillRounded(vg, col, tx, ty, TOGGLE_W, TOGGLE_H, TOGGLE_H * 0.5f);
        NvgUtil.setColor(col, NvgUtil.lerpColor(0x18FFFFFF, NvgUtil.withAlpha(accent, 0x66), activeP));
        NvgUtil.strokeRounded(vg, col, tx - 0.5f, ty - 0.5f, TOGGLE_W + 1f, TOGGLE_H + 1f, TOGGLE_H * 0.5f, 1f);

        float knobCx = tx + TOGGLE_H * 0.5f + (TOGGLE_W - TOGGLE_H) * activeP;
        NvgUtil.setColor(col, 0x40000000);
        NvgUtil.fillCircle(vg, col, knobCx, ty + TOGGLE_H * 0.5f + 1f, 5f);
        NvgUtil.setColor(col, 0xFFFFFFFF);
        NvgUtil.fillCircle(vg, col, knobCx, ty + TOGGLE_H * 0.5f, 5f);
    }

    private static String truncate(long vg, String text, float size, float maxWidth) {
        if (text == null || maxWidth <= 0f) return "";
        if (NvgUtil.textWidth(vg, text, size) <= maxWidth) return text;
        String ellipsis = "...";
        float ellipsisW = NvgUtil.textWidth(vg, ellipsis, size);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            sb.append(text.charAt(i));
            if (NvgUtil.textWidth(vg, sb.toString(), size) + ellipsisW > maxWidth) {
                if (sb.length() > 1) sb.setLength(sb.length() - 1);
                sb.append(ellipsis);
                break;
            }
        }
        return sb.toString();
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event) {
        if (!visible || !enabled) return false;

        float mx = (float) event.x();
        float my = (float) event.y();

        if (expanded && my > y + BASE_HEIGHT && settings.mouseClicked(event)) return true;
        if (!contains(mx, my)) return false;

        int btn = event.buttonInfo().button();
        float centerY = y + BASE_HEIGHT * 0.5f;
        float chevronCx = x + width - CHEVRON_INSET;
        boolean onChevron = mx >= chevronCx - 11f && mx <= chevronCx + 11f
                && my >= centerY - 11f && my <= centerY + 11f;

        if (onChevron && btn == 0) {
            toggleExpanded();
            return true;
        }

        if (my <= y + BASE_HEIGHT) {
            if (btn == 1) {
                toggleExpanded();
                return true;
            }
            if (btn == 0) {
                if ("ClickGUI".equalsIgnoreCase(module.getName())) {
                    toggleExpanded();
                } else {
                    module.toggle();
                }
                return true;
            }
        }

        return true;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        return settings.mouseDragged(event, dragX, dragY);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        return settings.keyPressed(event);
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        return settings.charTyped(event);
    }
}
