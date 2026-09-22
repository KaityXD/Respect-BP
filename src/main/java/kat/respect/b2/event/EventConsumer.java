package kat.respect.b2.event;

@FunctionalInterface
public interface EventConsumer {
    void accept(Event event);
}
