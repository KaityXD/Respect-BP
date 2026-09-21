package kat.respect.b2.gui.components;

import kat.respect.b2.bridge.ClickGuiSettings;
import kat.respect.b2.gui.ClickGuiScreen;
import kat.respect.b2.gui.GuiTheme;
import kat.respect.b2.gui.NvgUtil;
import kat.respect.b2.gui.SettingComponent;
import kat.respect.b2.module.setting.RangeSetting;
import net.minecraft.client.input.MouseButtonEvent;

public class RangeComponent extends SettingComponent {
    private static final float PAD = 10f;
    private static final float TRACK_H = 3.5f;

    private boolean draggingMin = false;
    private boolean draggingMax = false;

    private float animMinPct = -1f;
    private float animMaxPct = -1f;
    private float hoverMinAnim = 0f;
    private float hoverMaxAnim = 0f;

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
    public void render(float mouseX, float mouseY, int fontColor, int accentColor) {
        boolean hovered = isHovered(mouseX, mouseY);
        RangeSetting rs = getSetting();
        float dt = ClickGuiScreen.lastDt;

        if (hovered || draggingMin || draggingMax) {
            NvgUtil.fillRounded(x, y, width, height, GuiTheme.radius(), GuiTheme.current().subHover);
        }

        NvgUtil.drawText(rs.getName(), x + PAD, y + 2f, 9.0f, fontColor | 0xFF000000, NvgUtil.ALIGN_LEFT_TOP);

        String valStr = String.format("%.1f - %.1f", rs.getMinValue(), rs.getMaxValue());
        NvgUtil.drawText(valStr, x + width - PAD, y + 2f, 9.0f, accentColor | 0xFF000000, NvgUtil.ALIGN_RIGHT_TOP);

        float trackX = x + PAD;
        float trackW = width - PAD * 2;
        float trackY = y + 16f;

        double min = rs.getMin();
        double max = rs.getMax();
        double totalRange = max - min;
        if (totalRange <= 0) totalRange = 1.0;

        float targetMinPct = (float) Math.max(0.0, Math.min(1.0, (rs.getMinValue() - min) / totalRange));
        float targetMaxPct = (float) Math.max(0.0, Math.min(1.0, (rs.getMaxValue() - min) / totalRange));

        if (animMinPct < 0f) {
            animMinPct = targetMinPct;
            animMaxPct = targetMaxPct;
        } else {
            if (draggingMin) {
                animMinPct = targetMinPct;
            } else {
                animMinPct += (targetMinPct - animMinPct) * (1f - (float) Math.exp(-28.0 * dt));
                if (Math.abs(targetMinPct - animMinPct) < 0.001f) animMinPct = targetMinPct;
            }

            if (draggingMax) {
                animMaxPct = targetMaxPct;
            } else {
                animMaxPct += (targetMaxPct - animMaxPct) * (1f - (float) Math.exp(-28.0 * dt));
                if (Math.abs(targetMaxPct - animMaxPct) < 0.001f) animMaxPct = targetMaxPct;
            }
        }

        float fillX = trackX + trackW * animMinPct;
        float fillW = Math.max(1f, trackW * (animMaxPct - animMinPct));
        float minHandleX = trackX + trackW * animMinPct;
        float maxHandleX = trackX + trackW * animMaxPct;
        float handleY = trackY + TRACK_H * 0.5f;

        boolean nearMin = Math.abs(mouseX - minHandleX) <= 8f && Math.abs(mouseY - handleY) <= 8f;
        boolean nearMax = Math.abs(mouseX - maxHandleX) <= 8f && Math.abs(mouseY - handleY) <= 8f;

        float targetHoverMin = (nearMin || draggingMin) ? 1.0f : 0.0f;
        hoverMinAnim += (targetHoverMin - hoverMinAnim) * (1f - (float) Math.exp(-20.0 * dt));
        if (Math.abs(targetHoverMin - hoverMinAnim) < 0.002f) hoverMinAnim = targetHoverMin;

        float targetHoverMax = (nearMax || draggingMax) ? 1.0f : 0.0f;
        hoverMaxAnim += (targetHoverMax - hoverMaxAnim) * (1f - (float) Math.exp(-20.0 * dt));
        if (Math.abs(targetHoverMax - hoverMaxAnim) < 0.002f) hoverMaxAnim = targetHoverMax;

        // Rounded track & active range fill
        NvgUtil.fillRounded(trackX, trackY, trackW, TRACK_H, TRACK_H * 0.5f, 0xFF222033);
        NvgUtil.fillRounded(fillX, trackY, fillW, TRACK_H, TRACK_H * 0.5f, accentColor | 0xFF000000);

        // Circular Left Knob (Min)
        float minR = 4.0f + 1.2f * hoverMinAnim;
        if (hoverMinAnim > 0.01f) {
            NvgUtil.fillCircle(minHandleX, handleY, minR + 2.0f, NvgUtil.withAlpha(accentColor | 0xFF000000, Math.round(50 * hoverMinAnim)));
        }
        NvgUtil.fillCircle(minHandleX, handleY + 0.5f, minR, 0x40000000);
        NvgUtil.fillCircle(minHandleX, handleY, minR, 0xFFFFFFFF);
        NvgUtil.fillCircle(minHandleX, handleY, minR * 0.45f, accentColor | 0xFF000000);

        // Circular Right Knob (Max)
        float maxR = 4.0f + 1.2f * hoverMaxAnim;
        if (hoverMaxAnim > 0.01f) {
            NvgUtil.fillCircle(maxHandleX, handleY, maxR + 2.0f, NvgUtil.withAlpha(accentColor | 0xFF000000, Math.round(50 * hoverMaxAnim)));
        }
        NvgUtil.fillCircle(maxHandleX, handleY + 0.5f, maxR, 0x40000000);
        NvgUtil.fillCircle(maxHandleX, handleY, maxR, 0xFFFFFFFF);
        NvgUtil.fillCircle(maxHandleX, handleY, maxR * 0.45f, accentColor | 0xFF000000);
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
            boolean split = ClickGuiSettings.rangeSplitClick.getValue();

            if (split) {
                if (button == 0) {
                    draggingMin = true;
                    draggingMax = false;
                    updateMinValue(clickX);
                    return true;
                } else if (button == 1) {
                    draggingMax = true;
                    draggingMin = false;
                    updateMaxValue(clickX);
                    return true;
                }
            } else {
                if (button == 0) {
                    float trackX = x + PAD;
                    float trackW = width - PAD * 2;
                    double min = getSetting().getMin();
                    double totalRange = getSetting().getMax() - min;
                    if (totalRange <= 0) totalRange = 1.0;
                    float minX = trackX + (float) ((getSetting().getMinValue() - min) / totalRange) * trackW;
                    float maxX = trackX + (float) ((getSetting().getMaxValue() - min) / totalRange) * trackW;

                    if (Math.abs(clickX - minX) <= Math.abs(clickX - maxX)) {
                        draggingMin = true;
                        draggingMax = false;
                        updateMinValue(clickX);
                    } else {
                        draggingMax = true;
                        draggingMin = false;
                        updateMaxValue(clickX);
                    }
                    return true;
                } else if (button == 1) {
                    draggingMax = true;
                    draggingMin = false;
                    updateMaxValue(clickX);
                    return true;
                }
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
