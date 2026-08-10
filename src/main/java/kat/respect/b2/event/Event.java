package kat.respect.b2.event;

public abstract class Event {
    private boolean cancelled = false;
    private final boolean cancellable;

    protected Event(boolean cancellable) {
        this.cancellable = cancellable;
    }

    protected Event() {
        this(false);
    }

    public boolean isCancellable() {
        return cancellable;
    }

    public boolean isCancelled() {
        return cancelled;
    }

    public void setCancelled(boolean cancelled) {
        if (!cancellable) {
            throw new UnsupportedOperationException("Event " + getClass().getSimpleName() + " is not cancellable");
        }
        this.cancelled = cancelled;
    }

    public void cancel() {
        setCancelled(true);
    }
}
