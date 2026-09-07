package kat.respect.b2.event.events;

import kat.respect.b2.event.Event;

/**
 * Fired on the local player when the server confirms one of our kinetic-weapon
 * strikes connected (mace smash, spear charge strike, ...). Server side this is
 * {@code KineticWeapon.damageEntities(...)} broadcasting entity event (byte) 2
 * to the attacker after a successful {@code stabAttack} — the client consumes it
 * in {@code LivingEntity.handleEntityEvent} as the kinetic hit feedback (the
 * "damage tick" the server just applied). Arrives one round-trip after the hit
 * was sent, once per strike that actually dealt damage.
 */
public class KineticHitEvent extends Event {
}
