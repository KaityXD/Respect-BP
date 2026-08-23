package kat.respect.b2.gui.components;

import kat.respect.b2.gui.GuiTheme;
import kat.respect.b2.gui.NvgUtil;
import kat.respect.b2.gui.SettingComponent;
import kat.respect.b2.module.setting.RangeSetting;
import net.minecraft.client.input.MouseButtonEvent;
import org.lwjgl.nanovg.NVGColor;
import org.lwjgl.nanovg.NVGPaint;

public class RangeComponent extends SettingComponent {
    private static final float PAD = 10f;
    private static final float TRACK_H = 3f;
    private static final float HANDLE_W = 4f;
    private static final float HANDLE_H = 8f;

    private boolean draggingMin = false;
    private boolean draggingMax = false;

    public RangeComponent(RangeSetting setting, int x, int y, int width, int height) {
        super(setting, x, y, width, 24);
    }

    @Override
    public RangeSetting getSetting() {
        return (RangeSetting) super.getSetting();
    }

    @Override
    public int getHeight() {
        return 24;
    }

    @Override
    public void renderNanoVG(long vg, NVGColor col, NVGPaint paint, float mouseX, float mouseY, int fontColor, int accentColor) {
        boolean hovered = isHovered(mouseX, mouseY);
        RangeSetting rs = getSetting();

        if (hovered || draggingMin || draggingMax) {
            NvgUtil.setColor(col, GuiTheme.current().subHover);
            NvgUtil.fillRounded(vg, col, x, y, width, height, GuiTheme.radius());
        }

        // Setting Name (Font Color)
        NvgUtil.setColor(col, fontColor | 0xFF000000);
        NvgUtil.drawText(vg, col, rs.getName(), x + PAD, y + 2f, 9.0f, NvgUtil.ALIGN_LEFT_TOP);

        // Values label: "min - max" (Accent Color)
        String valStr = String.format("%.1f - %.1f", rs.getMinValue(), rs.getMaxValue());
        NvgUtil.setColor(col, accentColor | 0xFF000000);
        NvgUtil.drawText(vg, col, valStr, x + width - PAD, y + 2f, 9.0f, NvgUtil.ALIGN_RIGHT_TOP);

        // Track Math
        float trackX = x + PAD;
        float trackW = width - PAD * 2;
        float trackY = y + 16f;

        double min = rs.getMin();
        double max = rs.getMax();
        double totalRange = max - min;
        if (totalRange <= 0) totalRange = 1.0;

        float minPct = (float) Math.max(0.0, Math.min(1.0, (rs.getMinValue() - min) / totalRange));
        float maxPct = (float) Math.max(0.0, Math.min(1.0, (rs.getMaxValue() - min) / totalRange));

        float fillX = trackX + trackW * minPct;
        float fillW = Math.max(1f, trackW * (maxPct - minPct));

        // Base Track (Dark)
        NvgUtil.setColor(col, GuiTheme.current().sliderTrack);
        NvgUtil.fillRect(vg, col, trackX, trackY, trackW, TRACK_H);

        // Active Range Fill Bar (Accent Color)
        NvgUtil.setColor(col, accentColor | 0xFF000000);
        NvgUtil.fillRect(vg, col, fillX, trackY, fillW, TRACK_H);

        // Min Handle
        float minHandleX = fillX - HANDLE_W / 2f;
        float minHandleY = trackY + TRACK_H / 2f - HANDLE_H / 2f;
        NvgUtil.setColor(col, fontColor | 0xFF000000);
        NvgUtil.fillRect(vg, col, minHandleX, minHandleY, HANDLE_W, HANDLE_H);

        // Max Handle
        float maxHandleX = fillX + fillW - HANDLE_W / 2f;
        float maxHandleY = trackY + TRACK_H / 2f - HANDLE_H / 2f;
        NvgUtil.setColor(col, fontColor | 0xFF000000);
        NvgUtil.fillRect(vg, col, maxHandleX, maxHandleY, HANDLE_W, HANDLE_H);
    }

    private void updateMinValue(float mouseX) {
        RangeSetting rs = getSetting();
        double min = rs.getMin();
        double max = rs.getMax();
        double totalRange = max - min;
        float trackX = x + PAD;
        float trackW = width - PAD * 2;

        double pct = Math.max(0.0, Math.min(1.0, (mouseX - trackX) / trackW));
        double newVal = min + pct * totalRange;

        if (newVal > rs.getMaxValue()) {
            newVal = rs.getMaxValue();
        }
        rs.setMinValue(newVal);
    }

    private void updateMaxValue(float mouseX) {
        RangeSetting rs = getSetting();
        double min = rs.getMin();
        double max = rs.getMax();
        double totalRange = max - min;
        float trackX = x + PAD;
        float trackW = width - PAD * 2;

        double pct = Math.max(0.0, Math.min(1.0, (mouseX - trackX) / trackW));
        double newVal = min + pct * totalRange;

        if (newVal < rs.getMinValue()) {
            newVal = rs.getMinValue();
        }
        rs.setMaxValue(newVal);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (isHovered((float) event.x(), (float) event.y())) {
            float clickX = (float) event.x();
            int button = event.buttonInfo().button();
            if (button == 0) { // Left Click controls Left (Min) slider
                draggingMin = true;
                draggingMax = false;
                updateMinValue(clickX);
                return true;
            } else if (button == 1) { // Right Click controls Right (Max) slider
                draggingMax = true;
                draggingMin = false;
                updateMaxValue(clickX);
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        draggingMin = false;
        draggingMax = false;
        return false;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        // Track the absolute mouse position so the thumb follows the cursor
        // exactly at any GUI scale.
        if (draggingMin) {
            updateMinValue((float) event.x());
            return true;
        } else if (draggingMax) {
            updateMaxValue((float) event.x());
            return true;
        }
        return false;
    }
}
