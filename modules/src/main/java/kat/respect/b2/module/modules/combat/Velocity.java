package kat.respect.b2.module.modules.combat;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.PacketEvent;
import kat.respect.b2.event.events.TickEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.EnumSetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.util.MovementUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ServerboundPongPacket;
import net.minecraft.network.protocol.game.ClientboundExplodePacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.world.phys.Vec3;

import java.util.Optional;

/**
 * Velocity — port of LiquidBounce's ModuleVelocity (Modify + JumpReset essence).
 *
 * MODIFY: the knockback packet is rewritten with Horizontal/Vertical multipliers.
 * Both at 0 = full knockback cancel. When a multiplier is 0 the axis is instead
 * replaced by the player's current motion times the Motion* factor, so a stopped
 * axis never slows the other one down. Explosion knockback is rewritten the same
 * way, and the TransactionBuffer drops that many pong replies so the delayed
 * velocity is processed by the server before the position that spawned it.
 *
 * JUMPRESET: jumps at the right moment after a hit to cut incoming knockback —
 * the hit tick's hurtTime is 9, the player is grounded and sprinting. The jump
 * fires after N hits or after N ticks (Trigger), and is suppressed when the
 * velocity packet is a fall-damage set (x=z=0, y<0).
 */
public final class Velocity extends Module {

    public enum Mode {
        MODIFY, JUMPRESET
    }

    public enum Trigger {
        BY_HITS, BY_DELAY
    }

    public enum Filter {
        ALWAYS, ON_GROUND, IN_AIR
    }

    // ---- Modify ----
    private final EnumSetting<Mode> mode = new EnumSetting<>("Mode", Mode.MODIFY);
    private final NumberSetting horizontal = new NumberSetting("Horizontal", "Knockback multiplier, 0 = cancel", 0.0, -1.0, 1.0, 0.05);
    private final NumberSetting vertical = new NumberSetting("Vertical", "Knockback multiplier, 0 = cancel", 0.0, -1.0, 1.0, 0.05);
    private final NumberSetting motionHorizontal = new NumberSetting("Motion Horizontal", "Kept player motion fraction when Horizontal is 0", 0.0, 0.0, 1.0, 0.05);
    private final NumberSetting motionVertical = new NumberSetting("Motion Vertical", "Kept player motion fraction when Vertical is 0", 0.0, 0.0, 1.0, 0.05);
    private final NumberSetting chance = new NumberSetting("Chance", "Chance to modify the knockback", 100.0, 0.0, 100.0, 1.0);
    private final EnumSetting<Filter> filter = new EnumSetting<>("Filter", Filter.ALWAYS);
    private final BooleanSetting onlyMove = new BooleanSetting("Only Move", "Only modify knockback while moving", false);
    private final NumberSetting transactionBuffer = new NumberSetting("Transaction Buffer", "Pongs to drop so the server applies the delayed velocity first", 0.0, 0.0, 3.0, 1.0);
    private final BooleanSetting considerExplosion = new BooleanSetting("Consider Explosion", "Rewrite explosion knockback too", true);

    // ---- JumpReset ----
    private final NumberSetting jumpChance = new NumberSetting("Jump Chance", "Chance to jump on a hit", 100.0, 0.0, 100.0, 1.0);
    private final EnumSetting<Trigger> trigger = new EnumSetting<>("Trigger", Trigger.BY_DELAY);
    private final NumberSetting hitsUntilJump = new NumberSetting("Hits Until Jump", "Hits to take before the jump fires", 2.0, 0.0, 10.0, 1.0);
    private final NumberSetting ticksUntilJump = new NumberSetting("Ticks Until Jump", "Ticks to wait before the jump fires", 2.0, 0.0, 20.0, 1.0);

    private static final Minecraft mc = Minecraft.getInstance();

    private int pendingPongs = 0;
    private int limitUntilJump = 0;
    private boolean isFallDamage = false;

    public Velocity() {
        super("Velocity", "Mitigates or cancels incoming knockback impulses through packet modification, transaction confirmation buffering, and simulation-aligned velocity spoofing", Category.COMBAT);
        addSettings(mode, horizontal, vertical, motionHorizontal, motionVertical, chance, filter,
                onlyMove, transactionBuffer, considerExplosion, jumpChance, trigger, hitsUntilJump, ticksUntilJump);
        applyVisibility();
    }

    private void applyVisibility() {
        boolean jumpReset = mode.getValue() == Mode.JUMPRESET;
        horizontal.setVisibility(() -> mode.getValue() == Mode.MODIFY);
        vertical.setVisibility(() -> mode.getValue() == Mode.MODIFY);
        motionHorizontal.setVisibility(() -> mode.getValue() == Mode.MODIFY);
        motionVertical.setVisibility(() -> mode.getValue() == Mode.MODIFY);
        chance.setVisibility(() -> mode.getValue() == Mode.MODIFY);
        filter.setVisibility(() -> mode.getValue() == Mode.MODIFY);
        onlyMove.setVisibility(() -> mode.getValue() == Mode.MODIFY);
        transactionBuffer.setVisibility(() -> mode.getValue() == Mode.MODIFY);
        considerExplosion.setVisibility(() -> mode.getValue() == Mode.MODIFY);
        jumpChance.setVisibility(() -> mode.getValue() == Mode.JUMPRESET);
        trigger.setVisibility(() -> mode.getValue() == Mode.JUMPRESET);
        hitsUntilJump.setVisibility(() -> mode.getValue() == Mode.JUMPRESET && trigger.getValue() == Trigger.BY_HITS);
        ticksUntilJump.setVisibility(() -> mode.getValue() == Mode.JUMPRESET && trigger.getValue() == Trigger.BY_DELAY);
    }

    @Override
    protected void onEnable() {
        super.onEnable();
        pendingPongs = 0;
        limitUntilJump = 0;
        isFallDamage = false;
    }

    @EventHandler
    public void onPacket(PacketEvent event) {
        if (mc.player == null || mc.level == null) return;

        if (event.isSend()) {
            if (mode.getValue() == Mode.MODIFY && pendingPongs > 0
                    && event.getPacket() instanceof ServerboundPongPacket) {
                event.cancel();
                pendingPongs--;
            }
            return;
        }

        Packet<?> packet = event.getPacket();
        if (packet == null) return;

        if (packet instanceof ClientboundSetEntityMotionPacket motion) {
            if (motion.id() != mc.player.getId()) return;
            if (mode.getValue() == Mode.JUMPRESET) {
                // Any velocity packet re-arms the fall-damage state: if it is a
                // fall-damage set (x=z=0, y<0), later hits are told apart from it.
                Vec3 vel = motion.movement();
                isFallDamage = vel.x == 0.0 && vel.z == 0.0 && vel.y < 0;
            } else {
                handleModifyMotion(event, motion);
            }
        } else if (mode.getValue() == Mode.MODIFY && considerExplosion.getValue()
                && packet instanceof ClientboundExplodePacket explode
                && explode.playerKnockback().isPresent()) {
            handleModifyExplosion(event, explode);
        }
    }

    private void handleModifyMotion(PacketEvent event, ClientboundSetEntityMotionPacket packet) {
        if (!rollAndFilter()) return;

        double h = horizontal.getValue();
        double v = vertical.getValue();

        // Full cancel: the server never learns about the knockback.
        if (h == 0.0 && v == 0.0) {
            event.cancel();
            pendingPongs += transactionBuffer.getValueInt();
            return;
        }

        Vec3 vel = packet.movement();
        Vec3 current = mc.player.getDeltaMovement();
        double newX = h != 0.0 ? vel.x * h : current.x * motionHorizontal.getValue();
        double newZ = h != 0.0 ? vel.z * h : current.z * motionHorizontal.getValue();
        double newY = v != 0.0 ? vel.y * v : current.y * motionVertical.getValue();

        event.cancel();
        sendLocal(new ClientboundSetEntityMotionPacket(packet.id(), new Vec3(newX, newY, newZ)));
        pendingPongs += transactionBuffer.getValueInt();
    }

    private void handleModifyExplosion(PacketEvent event, ClientboundExplodePacket packet) {
        if (!rollAndFilter()) return;

        double h = horizontal.getValue();
        double v = vertical.getValue();
        Vec3 kb = packet.playerKnockback().get();

        event.cancel();
        sendLocal(new ClientboundExplodePacket(
                packet.center(), packet.radius(), packet.blockCount(),
                Optional.of(new Vec3(kb.x * h, kb.y * v, kb.z * h)),
                packet.explosionParticle(), packet.explosionSound(), packet.blockParticles()));
        pendingPongs += transactionBuffer.getValueInt();
    }

    /** Shared chance/filter/onlyMove gating for both knockback sources. */
    private boolean rollAndFilter() {
        if (Math.random() * 100.0 > chance.getValue()) return false;
        return switch (filter.getValue()) {
            case ALWAYS -> true;
            case ON_GROUND -> mc.player.onGround();
            case IN_AIR -> !mc.player.onGround();
        } && (!onlyMove.getValue() || MovementUtil.isMoving(mc.player));
    }

    /** Delivers the rewritten packet straight into the local connection handler. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private void sendLocal(Packet packet) {
        ClientPacketListener connection = mc.getConnection();
        if (connection != null) {
            try {
                packet.handle(connection);
            } catch (Throwable ignored) {
            }
        }
    }

    @EventHandler
    public void onTick(TickEvent event) {
        if (!event.isPre()) return;
        if (mode.getValue() != Mode.JUMPRESET) return;
        if (mc.player == null) return;

        // To alter velocity when receiving knockback, the player must be sprinting.
        if (mc.player.hurtTime != 9 || !mc.player.onGround() || !mc.player.isSprinting()
                || isFallDamage || !isJumpCooldownOver() || !jumpRoll()) {
            updateJumpLimit();
            return;
        }

        mc.player.jumpFromGround();
        limitUntilJump = 0;
    }

    private boolean isJumpCooldownOver() {
        return switch (trigger.getValue()) {
            case BY_HITS -> limitUntilJump >= hitsUntilJump.getValueInt();
            case BY_DELAY -> limitUntilJump >= ticksUntilJump.getValueInt();
        };
    }

    private void updateJumpLimit() {
        if (trigger.getValue() == Trigger.BY_HITS) {
            if (mc.player.hurtTime == 9) {
                limitUntilJump++;
            }
            return;
        }
        limitUntilJump++;
    }

    private boolean jumpRoll() {
        return Math.random() * 100.0 <= jumpChance.getValue();
    }
}
