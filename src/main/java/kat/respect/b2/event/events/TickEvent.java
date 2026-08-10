package kat.respect.b2.event.events;

import kat.respect.b2.event.Event;

public class TickEvent extends Event {
    public enum Phase { PRE, POST }

    private final Phase phase;

    public TickEvent(Phase phase) {
        this.phase = phase;
    }

    public Phase getPhase() {
        return phase;
    }

    public boolean isPre() {
        return phase == Phase.PRE;
    }

    public boolean isPost() {
        return phase == Phase.POST;
    }
}
