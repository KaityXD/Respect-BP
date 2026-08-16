package kat.respect.b2.module.modules.combat;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.EventPriority;
import kat.respect.b2.event.events.ClickAttackEvent;
import kat.respect.b2.event.events.PacketEvent;
import kat.respect.b2.event.events.PlayerTickEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.ModuleManager;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.EnumSetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.rotation.RotationManager;
import kat.respect.b2.util.PacketUtils;
import kat.respect.b2.util.RotationEngine;
import kat.respect.b2.util.RotationUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundAttackPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * HitFlick — built on the managed rotation engine.
 *
 * On a left click the camera (or the packets, in SILENT mode) flicks away from
 * the target by the configured angle, then the hit lands while the rotation is
 * still displaced — redirecting the knockback the enemy receives. The return
 * rotation is the engine's smooth relative snap-back.
 */
public class HitFlick extends Module {

    public enum Mode { SILENT, CAMERA }

    private final EnumSetting<Mode> mode = new EnumSetting<>("Mode", "SILENT = packets only, CAMERA = real view flicks", Mode.SILENT);
    private final NumberSetting angle = new NumberSetting("Angle", "Flick offset angle in degrees", 180.0, 0.0, 360.0, 5.0);
    private final NumberSetting chance = new NumberSetting("Chance", "Chance to flick on each click (%)", 100.0, 0.0, 100.0, 1.0);
    private final NumberSetting flickDelay = new NumberSetting("Flick Delay", "Delay between flick completion and the hit (ticks)", 0.0, 0.0, 5.0, 1.0);
    private final NumberSetting flickSpeed = new NumberSetting("Flick Speed", "Flick rotation speed in degrees/second", 540.0, 90.0, 1440.0, 10.0);
    private final BooleanSetting randomizeOffset = new BooleanSetting("Randomize Offset", "Randomize the flick angle on every hit", false);
    private final NumberSetting randomizeRange = new NumberSetting("Randomize Range", "Max degrees of random offset", 20.0, 0.0, 90.0, 1.0);
    private final BooleanSetting strafeInvert = new BooleanSetting("Strafe Invert", "Invert the strafe direction while flicking", false);
    private final BooleanSetting selectHits = new BooleanSetting("Select Hits", "Only flick when the target was recently hit (hurtTime check)", false);
    private final BooleanSetting blink = new BooleanSetting("Blink", "Hold movement packets while flicking, flush on the attack", false);
    private final BooleanSetting sprintReset = new BooleanSetting("Sprint Reset", "Sprint reset at flick start", false);

    private static final Minecraft mc = Minecraft.getInstance();

    private enum State {
        IDLE,
        FLICKING,
        ATTACKING
    }

    private State state = State.IDLE;
    private LivingEntity target;
    private float flickYaw;
    private float flickPitch;
    private int stateTicks;
    private int delayTicks;

    private final List<Packet<?>> blinkBuffer = new ArrayList<>();
    private boolean blinkArmed;

    public HitFlick() {
        super("HitFlick", "Redirects enemy knockback by flicking the rotation away at the moment of the hit", Category.COMBAT);
        randomizeRange.setVisibility(() -> randomizeOffset.getValue());
        addSettings(mode, angle, chance, flickDelay, flickSpeed, randomizeOffset, randomizeRange,
                strafeInvert, selectHits, blink, sprintReset);
    }

    @Override
    protected void onEnable() {
        resetFlick();
    }

    @Override
    protected void onDisable() {
        resetFlick();
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onClickAttack(ClickAttackEvent event) {
        if (event.isCancelled()) return;
        if (mc.player == null || mc.level == null) return;

        Entity hit = mc.hitResult instanceof EntityHitResult ehr ? ehr.getEntity() : null;
        if (!(hit instanceof LivingEntity livingTarget) || !isTargetAllowed(livingTarget)) return;
        if (selectHits.getValue() && livingTarget.hurtTime > 11) return;
        if (ThreadLocalRandom.current().nextDouble() * 100.0 > chance.getValue()) return;

        RotationManager rm = RotationManager.INSTANCE;
        rm.rotationControlClaim.setPriority(this, RotationUtils.Priority.HIGHEST.getValue());
        if (!rm.rotationControlClaim.acquire(this)) {
            return;
        }

        event.cancel();
        startFlick(livingTarget);
    }

    @EventHandler
    public void onPlayerTick(PlayerTickEvent event) {
        if (mc.player == null || mc.level == null) {
            resetFlick();
            return;
        }

        if (state == State.IDLE) {
            if (!RotationManager.INSTANCE.rotationControlClaim.isOwnedBy(this)) {
                resetFlick();
            }
            return;
        }

        if (!RotationManager.INSTANCE.rotationControlClaim.isOwnedBy(this)) {
            resetFlick();
            return;
        }

        if (target == null || target.isRemoved() || target.isDeadOrDying()
                || mc.player.distanceTo(target) > 6.0) {
            resetFlick();
            return;
        }

        switch (state) {
            case FLICKING -> {
                stateTicks++;
                boolean rotated = RotationEngine.aim(this)
                        .to(flickYaw, flickPitch)
                        .speed(flickSpeed.getValue().floatValue())
                        .priority(RotationUtils.Priority.HIGHEST)
                        .aimType(RotationUtils.AimType.REGULAR)
                        .silent(mode.getValue() == Mode.SILENT)
                        .execute();
                if (rotated && stateTicks >= 5 && hasReachedFlickRotation()) {
                    state = State.ATTACKING;
                    stateTicks = 0;
                    delayTicks = flickDelay.getValue().intValue();
                }
            }
            case ATTACKING -> {
                if (delayTicks > 0) {
                    delayTicks--;
                    return;
                }
                stateTicks++;
                if (stateTicks > 7) {
                    resetFlick();
                    return;
                }
                if (blinkArmed) {
                    flushBlink();
                }
                RotationManager.INSTANCE.applyManagedMouseOver();
                mc.player.swing(InteractionHand.MAIN_HAND);
                mc.gameMode.attack(mc.player, target);
                mc.player.resetAttackStrengthTicker();
                if (stateTicks >= 2) {
                    resetFlick();
                }
            }
            case IDLE -> {
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPacketSend(PacketEvent event) {
        if (!blinkArmed || state == State.IDLE || event.isReceive() || event.isCancelled()) {
            return;
        }
        if (event.getPacket() instanceof ServerboundAttackPacket) {
            flushBlink();
            return;
        }
        event.cancel();
        blinkBuffer.add(event.getPacket());
    }

    private void startFlick(LivingEntity target) {
        this.target = target;
        stateTicks = 0;
        delayTicks = 0;

        Vec3 aimPoint = closestPointOnBox(mc.player.getEyePosition(), target.getBoundingBox());
        float[] aimRot = RotationUtils.calculate(mc.player.getEyePosition(), aimPoint);

        float offset = computeFlickOffset();
        flickYaw = Mth.wrapDegrees(aimRot[0] + offset);
        flickPitch = Mth.clamp(aimRot[1], -90.0f, 90.0f);

        RotationManager.INSTANCE.setStrafeInvert(strafeInvert.getValue());
        if (sprintReset.getValue() && mc.player.isSprinting()) {
            mc.player.setSprinting(false);
        }
        if (blink.getValue()) {
            blinkArmed = true;
        }
        state = State.FLICKING;
    }

    private float computeFlickOffset() {
        float offset = angle.getValue().floatValue();
        if (randomizeOffset.getValue()) {
            float range = randomizeRange.getValue().floatValue();
            if (range > 0.0f) {
                offset += (float) ThreadLocalRandom.current().nextGaussian() * range;
            }
        }
        float normalized = Mth.wrapDegrees(offset);
        return normalized > 180.0f ? normalized - 360.0f : normalized;
    }

    private Vec3 closestPointOnBox(Vec3 eye, AABB box) {
        return new Vec3(
                Mth.clamp(eye.x, box.minX, box.maxX),
                Mth.clamp(eye.y, box.minY, box.maxY),
                Mth.clamp(eye.z, box.minZ, box.maxZ)
        );
    }

    private boolean hasReachedFlickRotation() {
        float managedYaw = RotationManager.INSTANCE.getManagedYaw();
        float managedPitch = RotationManager.INSTANCE.getManagedPitch();
        float yawDiff = Math.abs(Mth.wrapDegrees(flickYaw - managedYaw));
        float pitchDiff = Math.abs(flickPitch - managedPitch);
        return (yawDiff < 6.0f || yawDiff > 354.0f) && pitchDiff < 6.0f;
    }

    private void flushBlink() {
        if (!blinkBuffer.isEmpty()) {
            for (Packet<?> packet : blinkBuffer) {
                PacketUtils.send(packet);
            }
            blinkBuffer.clear();
        }
        blinkArmed = false;
    }

    private boolean isTargetAllowed(LivingEntity target) {
        if (target == null || target == mc.player || !target.isAlive()) return false;
        if (target instanceof Player p) {
            if (p.isCreative() || p.isSpectator()) return false;
            if (kat.respect.b2.friend.FriendManager.INSTANCE.isFriend(p.getGameProfile().name())) return false;
            kat.respect.b2.module.modules.misc.Teams teams = (kat.respect.b2.module.modules.misc.Teams)
                    ModuleManager.INSTANCE.getModule(kat.respect.b2.module.modules.misc.Teams.class);
            if (teams != null && teams.isTeammate(p)) return false;
        }
        return true;
    }

    private void resetFlick() {
        state = State.IDLE;
        target = null;
        stateTicks = 0;
        delayTicks = 0;
        RotationManager.INSTANCE.setStrafeInvert(false);
        RotationEngine.restore(this).execute();
        if (blinkArmed) {
            flushBlink();
        }
    }
}