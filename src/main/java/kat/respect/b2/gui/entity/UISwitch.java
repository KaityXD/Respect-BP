package kat.respect.b2.gui.entity;

import kat.respect.b2.gui.GuiTheme;
import kat.respect.b2.gui.NvgUtil;
import net.minecraft.client.input.MouseButtonEvent;
import org.lwjgl.nanovg.NVGColor;
import org.lwjgl.nanovg.NVGPaint;

import java.util.function.Consumer;

/**
 * Modern iOS-style pill toggle switch.
 * Compact, lean design: smooth knob translation, track color blend,
 * and a tiny drop shadow — no heavy outline.
 */
public class UISwitch extends UIEntity {

    private boolean checked = false;
    private Consumer<Boolean> toggleListener;

    public UISwitch(boolean checked) {
        this.checked = checked;
        this.width = 26f;
        this.height = 14f;
        this.radius = 7f;
    }

    public UISwitch checked(boolean checked) {
        this.checked = checked;
        return this;
    }

    public boolean isChecked() {
        return checked;
    }

    public void setChecked(boolean checked) {
        this.checked = checked;
    }

    public UISwitch onToggle(Consumer<Boolean> listener) {
        this.toggleListener = listener;
        return this;
    }

    @Override
    protected void renderSelf(long vg, NVGColor col, NVGPaint paint, float mouseX, float mouseY) {
        float target = checked ? 1.0f : 0.0f;
        float progress = anim("toggle", target, 16.0f);

        GuiTheme theme = GuiTheme.current();
        int accentColor = theme.accentColor | 0xFF000000;
        int idleTrack = 0xFF2E2B44;

        // Blend track background
        int trackColor = NvgUtil.lerpColor(idleTrack, accentColor, progress);
        if (hovered) {
            trackColor = NvgUtil.brighten(trackColor, 0.12f);
        }

        float r = height * 0.5f;
        NvgUtil.setColor(col, trackColor);
        NvgUtil.fillRounded(vg, col, x, y, width, height, r);

        // Inner shade on the off track so it reads as a recessed groove
        if (progress < 0.5f) {
            NvgUtil.setColor(col, 0x14FFFFFF);
            NvgUtil.strokeRounded(vg, col, x - 0.5f, y - 0.5f, width + 1f, height + 1f, r, 1f);
        }

        // Knob
        float knobPad = 2.0f;
        float knobDiameter = height - (knobPad * 2.0f);
        float minKnobX = x + knobPad;
        float maxKnobX = x + width - knobDiameter - knobPad;
        float knobX = minKnobX + (maxKnobX - minKnobX) * progress;
        float knobY = y + knobPad;
        float knobR = knobDiameter * 0.5f;

        // Knob drop shadow
        NvgUtil.setColor(col, 0x2A000000);
        NvgUtil.fillCircle(vg, col, knobX + knobR + 0.25f, knobY + knobR + 0.75f, knobR);

        // Knob body
        NvgUtil.setColor(col, 0xFFFFFFFF);
        NvgUtil.fillCircle(vg, col, knobX + knobR, knobY + knobR, knobR);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event) {
        if (!visible || !enabled) return false;
        if (contains((float) event.x(), (float) event.y()) && event.buttonInfo().button() == 0) {
            checked = !checked;
            if (toggleListener != null) {
                toggleListener.accept(checked);
            }
            return true;
        }
        return false;
    }
}
