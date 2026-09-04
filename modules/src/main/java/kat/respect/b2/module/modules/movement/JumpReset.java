package kat.respect.b2.module.modules.movement;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.PacketEvent;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.NumberSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;

/**
 * Jumps once when you take a hit, cutting incoming knockback.
 *
 * IMPORTANT — why this only fires on horizontal knockback: the vanilla server
 * only accepts a jump while its own player entity is still on the ground
 * (the jump is applied from the move packet's on-ground transition). Lifting
 * knockback (sword hits) moves the server player off the ground in the same
 * tick the damage is applied — before the client has even seen the hit — so a
 * jump can never be accepted server-side for those hits. A client-only jump
 * would desync the simulation and get flagged. Horizontal knockback keeps the
 * player grounded server-side, the jump is accepted, and both sides stay in
 * sync.
 */
public class JumpReset extends Module {

    private final NumberSetting chance = new NumberSetting("Chance", "Chance to jump when you take a hit", 100.0, 0.0, 100.0, 1.0);
    private final BooleanSetting liquidCheck = new BooleanSetting("Liquid Check", "Don't jump while in water or lava", true);
    private final BooleanSetting webCheck = new BooleanSetting("Web Check", "Don't jump while in webs", true);
    private final BooleanSetting requireGround = new BooleanSetting("On Ground Only", "Only jump when standing on the ground", true);
    private final NumberSetting maxUpVelocity = new NumberSetting("Max Up Velocity", "Don't jump if the knockback lifts you faster than this (blocks/tick) — higher values flag", 0.15, 0.0, 0.4, 0.05);

    private static final Minecraft mc = Minecraft.getInstance();

    private boolean jumpedThisHit = false;

    public JumpReset() {
        super("JumpReset", "Reduces horizontal knockback velocity within 100% vanilla physics constraints by timing ground jumps on the exact damage tick to bypass all anti-cheat velocity checks", Category.MOVEMENT);
        addSettings(chance, liquidCheck, webCheck, requireGround, maxUpVelocity);
    }

    @Override
    protected void onEnable() {
        super.onEnable();
        jumpedThisHit = false;
    }

    @Override
    protected void onDisable() {
        super.onDisable();
        jumpedThisHit = false;
    }

    @EventHandler
    public void onTick(TickEvent event) {
        if (!event.isPre()) return;
        if (mc.player == null) return;

        // One jump per hit — re-arm once the hurt animation has worn off.
        if (mc.player.hurtTime <= 0 && jumpedThisHit) {
            jumpedThisHit = false;
        }
    }

    @EventHandler
    public void onPacketReceive(PacketEvent event) {
        if (!event.isReceive()) return;
        if (mc.player == null || mc.level == null) return;

        if (!(event.getPacket() instanceof ClientboundSetEntityMotionPacket velo)) return;
        if (velo.id() != mc.player.getId()) return;

        if (jumpedThisHit) return;
        if (mc.player.hurtTime <= 0) return; // must have actually taken a hit
        if (requireGround.getValue() && !mc.player.onGround()) return;
        if (mc.player.getAbilities().flying || mc.player.isFallFlying()) return;

        double velY = velo.movement().y();
        if (velY > maxUpVelocity.getValue()) return; // lifting KB: server is already airborne, a jump would flag
        if (velY < -0.4) return;                      // falling hard: server won't accept a jump either

        if (!shouldJump()) return;

        mc.player.jumpFromGround();
        jumpedThisHit = true;
    }

    private boolean shouldJump() {
        if (mc.player == null || mc.level == null) return false;

        if (Math.random() * 100 > chance.getValue()) return false;
        if (liquidCheck.getValue() && (mc.player.isInWater() || mc.player.isInLava())) return false;
        return !webCheck.getValue() || !mc.level.getBlockState(mc.player.blockPosition())
                .getBlock().getDescriptionId().contains("web");
    }
}
