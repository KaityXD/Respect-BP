package kat.respect.b2.gui.entity;

import kat.respect.b2.gui.GuiTheme;
import kat.respect.b2.gui.NvgUtil;
import net.minecraft.client.input.MouseButtonEvent;
import org.lwjgl.nanovg.NVGColor;
import org.lwjgl.nanovg.NVGPaint;

import java.util.List;
import java.util.function.Consumer;

/**
 * Modern mode / enum dropdown selector entity.
 * Displays mode in a crisp rounded pill with cycling and hover highlights.
 */
public class UIDropdown extends UIEntity {

    private String label = "";
    private List<String> modes;
    private int selectedIndex = 0;
    private Consumer<String> selectListener;

    public UIDropdown(String label, List<String> modes, String current) {
        this.label = label != null ? label : "";
        this.modes = modes;
        if (modes != null && current != null) {
            int idx = modes.indexOf(current);
            if (idx >= 0) this.selectedIndex = idx;
        }
        this.height = 20f;
    }

    public UIDropdown onSelect(Consumer<String> listener) {
        this.selectListener = listener;
        return this;
    }

    public String getSelected() {
        if (modes == null || modes.isEmpty()) return "";
        return modes.get(Math.max(0, Math.min(modes.size() - 1, selectedIndex)));
    }

    public void setSelected(String val) {
        if (modes != null && val != null) {
            int idx = modes.indexOf(val);
            if (idx >= 0) this.selectedIndex = idx;
        }
    }

    @Override
    protected void renderSelf(long vg, NVGColor col, NVGPaint paint, float mouseX, float mouseY) {
        GuiTheme theme = GuiTheme.current();
        int fontColor = theme.fontColor | 0xFF000000;
        int accentColor = theme.accentColor | 0xFF000000;

        // Label on left
        if (!label.isEmpty()) {
            NvgUtil.setColor(col, fontColor);
            NvgUtil.drawText(vg, col, label, x, y + 4f, 9.5f, NvgUtil.ALIGN_LEFT_TOP);
        }

        // Mode Pill on right
        String current = getSelected();
        float textW = NvgUtil.textWidth(vg, current, 9.0f);
        float pillW = Math.max(50f, textW + 20f);
        float pillH = 16f;
        float pillX = x + width - pillW;
        float pillY = y + 2f;
        float pillR = 4f;

        boolean pillHovered = mouseX >= pillX && mouseX <= pillX + pillW && mouseY >= pillY && mouseY <= pillY + pillH;
        float hoverP = anim("hover", pillHovered ? 1.0f : 0.0f, 14.0f);

        int pillBg = NvgUtil.lerpColor(0xFF222033, 0xFF2A2840, hoverP);
        NvgUtil.setColor(col, pillBg);
        NvgUtil.fillRounded(vg, col, pillX, pillY, pillW, pillH, pillR);

        int pillBorder = NvgUtil.lerpColor(0x20FFFFFF, NvgUtil.withAlpha(accentColor, 0x88), hoverP);
        NvgUtil.setColor(col, pillBorder);
        NvgUtil.strokeRounded(vg, col, pillX - 0.5f, pillY - 0.5f, pillW + 1f, pillH + 1f, pillR, 1.0f);

        // Value text
        NvgUtil.setColor(col, accentColor);
        NvgUtil.drawText(vg, col, current, pillX + 6f, pillY + 3.5f, 9.0f, NvgUtil.ALIGN_LEFT_TOP);

        // Mini chevron hint
        NvgUtil.setColor(col, 0x80FFFFFF);
        NvgUtil.drawChevronDown(vg, col, pillX + pillW - 6f, pillY + pillH * 0.5f, 2.5f);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event) {
        if (!visible || !enabled || modes == null || modes.isEmpty()) return false;
        if (contains((float) event.x(), (float) event.y())) {
            int btn = event.buttonInfo().button();
            if (btn == 0) { // Left click -> next
                selectedIndex = (selectedIndex + 1) % modes.size();
                if (selectListener != null) selectListener.accept(getSelected());
                return true;
            } else if (btn == 1) { // Right click -> previous
                selectedIndex = (selectedIndex - 1 + modes.size()) % modes.size();
                if (selectListener != null) selectListener.accept(getSelected());
                return true;
            }
        }
        return false;
    }
}
