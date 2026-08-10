package kat.respect.b2.event.events;

import kat.respect.b2.event.Event;
import net.minecraft.world.entity.LivingEntity;

/**
 * Fired at the head of MultiPlayerGameMode#attack, cancellable. Cancelling
 * suppresses the vanilla attack so modules (e.g. MaceSwap) can re-do it with
 * a swapped item.
 */
public class AttackEvent extends Event {
    private final LivingEntity target;

    public AttackEvent(LivingEntity target) {
        super(true);
        this.target = target;
    }

    public LivingEntity getTarget() {
        return target;
    }
}
