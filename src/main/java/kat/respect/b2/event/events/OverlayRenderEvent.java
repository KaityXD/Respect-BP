package kat.respect.b2.event.events;

import kat.respect.b2.event.Event;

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
