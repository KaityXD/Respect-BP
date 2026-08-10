package kat.respect.b2.event.events;

import kat.respect.b2.event.Event;
import net.minecraft.network.protocol.Packet;

public class PacketEvent extends Event {
    public enum Direction { SEND, RECEIVE }

    private final Direction direction;
    private final Packet<?> packet;

    public PacketEvent(Direction direction, Packet<?> packet) {
        super(true);
        this.direction = direction;
        this.packet = packet;
    }

    public Direction getDirection() {
        return direction;
    }

    public boolean isSend() {
        return direction == Direction.SEND;
    }

    public boolean isReceive() {
        return direction == Direction.RECEIVE;
    }

    public Packet<?> getPacket() {
        return packet;
    }
}
