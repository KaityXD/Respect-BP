package kat.respect.b2.event.events;

import kat.respect.b2.event.Event;

/**
 * Fired right before the frame flip while the NanoVG renderer is active
 * (OpenGL). Coordinates are Minecraft GUI-scaled units, so 1 unit = 1 gui
 * pixel. Content drawn here sits above everything else, including the
 * ClickGUI. Draw with {@code kat.respect.b2.gui.NvgUtil} (the vg context is
 * already inside a begin/end frame).
 */
public class OverlayRenderEvent extends Event {
    private final long vg;
    private final float screenW;
    private final float screenH;

    public OverlayRenderEvent(long vg, float screenW, float screenH) {
        this.vg = vg;
        this.screenW = screenW;
        this.screenH = screenH;
    }

    public long getVg() {
        return vg;
    }

    public float getScreenW() {
        return screenW;
    }

    public float getScreenH() {
        return screenH;
    }
}
