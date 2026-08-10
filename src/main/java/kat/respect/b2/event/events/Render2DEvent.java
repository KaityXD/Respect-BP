package kat.respect.b2.event.events;

import kat.respect.b2.event.Event;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Fired every rendered frame while in game (tail of Gui.extractRenderState).
 * 26.1.2 renders HUD state through GuiGraphicsExtractor + DeltaTracker.
 */
public class Render2DEvent extends Event {
    private final GuiGraphicsExtractor graphics;
    private final DeltaTracker deltaTracker;

    public Render2DEvent(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
        this.graphics = graphics;
        this.deltaTracker = deltaTracker;
    }

    public GuiGraphicsExtractor getGraphics() {
        return graphics;
    }

    public DeltaTracker getDeltaTracker() {
        return deltaTracker;
    }

    public float getTickDelta() {
        return deltaTracker.getGameTimeDeltaPartialTick(false);
    }
}
