package kat.respect.b2.gui.entity;

import kat.respect.b2.gui.GuiTheme;
import kat.respect.b2.gui.NvgUtil;
import net.minecraft.client.input.MouseButtonEvent;
import org.lwjgl.nanovg.NVGColor;
import org.lwjgl.nanovg.NVGPaint;

import java.util.function.Consumer;

/**
 * Modern smooth slider entity for numeric settings.
 * Features rounded track, animated accent fill, circular glowing thumb, and value readout.
 */
public class UISlider extends UIEntity {

    private String label = "";
    private double min = 0.0;
    private double max = 100.0;
    private double value = 50.0;
    private double step = 1.0;
    private boolean dragging = false;
    private Consumer<Double> changeListener;

    public UISlider(String label, double min, double max, double value, double step) {
        this.label = label != null ? label : "";
        this.min = min;
        this.max = max;
        this.value = value;
        this.step = step;
        this.height = 24f;
    }

    public UISlider onChange(Consumer<Double> listener) {
        this.changeListener = listener;
        return this;
    }

    public double getValue() {
        return value;
    }

    public void setValue(double val) {
        this.value = Math.max(min, Math.min(max, val));
    }

    @Override
    protected void renderSelf(long vg, NVGColor col, NVGPaint paint, float mouseX, float mouseY) {
        GuiTheme theme = GuiTheme.current();
        int accentColor = theme.accentColor | 0xFF000000;
        int fontColor = theme.fontColor | 0xFF000000;
        int dimColor = theme.dimText;

        // Header line: Label on left, formatted value on right
        if (!label.isEmpty()) {
            NvgUtil.setColor(col, fontColor);
            NvgUtil.drawText(vg, col, label, x, y + 1f, 9.5f, NvgUtil.ALIGN_LEFT_TOP);
        }

        String valStr = (step % 1.0 == 0)
                ? String.valueOf((long) Math.round(value))
                : String.format("%.2f", value);
        NvgUtil.setColor(col, accentColor);
        NvgUtil.drawText(vg, col, valStr, x + width, y + 1f, 9.5f, NvgUtil.ALIGN_RIGHT_TOP);

        // Track bar
        float trackY = y + 16f;
        float trackH = 4f;
        float trackR = 2f;
        float trackW = width;

        // Background track
        NvgUtil.setColor(col, 0xFF222033);
        NvgUtil.fillRounded(vg, col, x, trackY, trackW, trackH, trackR);

        // Filled progress
        double pct = max > min ? Math.max(0.0, Math.min(1.0, (value - min) / (max - min))) : 0.0;
        float fillTarget = (float) (trackW * pct);
        float fillW = anim("fill", fillTarget, 20.0f);
        fillW = Math.max(0f, Math.min(trackW, fillW));

        if (fillW > 0) {
            NvgUtil.setColor(col, accentColor);
            NvgUtil.fillRounded(vg, col, x, trackY, fillW, trackH, trackR);
        }

        // Knob thumb
        float knobRadius = (hovered || dragging) ? 6f : 5f;
        float knobAnimR = anim("knobR", knobRadius, 14.0f);
        float knobCx = x + fillW;
        float knobCy = trackY + trackH * 0.5f;

        // Knob glow / shadow
        NvgUtil.setColor(col, 0x40000000);
        NvgUtil.fillCircle(vg, col, knobCx, knobCy + 1f, knobAnimR);

        // Knob body
        NvgUtil.setColor(col, 0xFFFFFFFF);
        NvgUtil.fillCircle(vg, col, knobCx, knobCy, knobAnimR);
        NvgUtil.setColor(col, accentColor);
        NvgUtil.fillCircle(vg, col, knobCx, knobCy, knobAnimR * 0.45f);
    }

    private void updateValueFromMouse(float mouseX) {
        if (width <= 0) return;
        double pct = Math.max(0.0, Math.min(1.0, (mouseX - x) / width));
        double rawVal = min + pct * (max - min);
        if (step > 0) {
            rawVal = Math.round(rawVal / step) * step;
        }
        rawVal = Math.max(min, Math.min(max, rawVal));
        if (Math.abs(rawVal - value) > 0.00001) {
            this.value = rawVal;
            if (changeListener != null) {
                changeListener.accept(this.value);
            }
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event) {
        if (!visible || !enabled) return false;
        if (contains((float) event.x(), (float) event.y()) && event.buttonInfo().button() == 0) {
            dragging = true;
            updateValueFromMouse((float) event.x());
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (event.buttonInfo().button() == 0) {
            dragging = false;
        }
        return false;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        if (dragging) {
            updateValueFromMouse((float) event.x());
            return true;
        }
        return false;
    }
}
