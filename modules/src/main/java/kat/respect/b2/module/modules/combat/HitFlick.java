package kat.respect.b2.module.modules.combat;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.EventPriority;
import kat.respect.b2.event.events.ClickAttackEvent;
import kat.respect.b2.event.events.PacketEvent;
import kat.respect.b2.event.events.PlayerTickEvent;
import kat.respect.b2.friend.FriendManager;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.ModuleManager;
import kat.respect.b2.module.modules.misc.Teams;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.EnumSetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.rotation.AdaptiveRotationController;
import kat.respect.b2.rotation.RotationManager;
import kat.respect.b2.util.PacketUtils;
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
 * HitFlick — Redirects enemy knockback by flicking the rotation away at the moment of the hit,
 * ported from Vape's combat architecture.
 *
 * Supports both SILENT (packet-only with WASD preservation) and CAMERA modes, with
 * optional blink packet choking, sprint resetting, and smooth adaptive recovery.
 */
public class HitFlick extends Module {

    public enum Mode { SILENT, CAMERA }

    private final EnumSetting<Mode> mode = new EnumSetting<>("Mode", "SILENT = packets only, CAMERA = real view flicks", Mode.SILENT);
    private final NumberSetting angle = new NumberSetting("Angle", "Flick offset angle in degrees", 180.0, 0.0, 360.0, 5.0);
    private final NumberSetting chance = new NumberSetting("Chance", "Chance to flick on each click (%)", 100.0, 0.0, 100.0, 1.0);
    private final NumberSetting flickDelay = new NumberSetting("Flick Delay", "Delay between flick completion and the hit (ticks)", 0.0, 0.0, 5.0, 1.0);
    private final NumberSetting flickSpeed = new NumberSetting("Flick Speed", "Flick rotation speed in degrees/second", 720.0, 90.0, 1440.0, 10.0);
    private final BooleanSetting randomizeOffset = new BooleanSetting("Randomize Offset", "Randomize the flick angle on every hit", false);
    private final NumberSetting randomizeRange = new NumberSetting("Randomize Range", "Max degrees of random offset", 20.0, 0.0, 90.0, 1.0);
    private final BooleanSetting strafeInvert = new BooleanSetting("Strafe Invert", "Invert the flick direction based on strafe movement", false);
    private final BooleanSetting selectHits = new BooleanSetting("Select Hits", "Only flick when the target is vulnerable (hurtTime <= 10)", false);
    private final BooleanSetting blink = new BooleanSetting("Blink", "Hold movement packets while flicking, flush on the attack", false);
    private final BooleanSetting sprintReset = new BooleanSetting("Sprint Reset", "Reset sprinting when flicking starts", false);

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
    private AdaptiveRotationController controller;

    private final List<Packet<?>> blinkBuffer = new ArrayList<>();
    private boolean blinkArmed;

    public HitFlick() {
        super("HitFlick", "Redirects enemy knockback by flicking rotation away on attack", Category.COMBAT);
        randomizeRange.setVisibility(randomizeOffset::getValue);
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
        if (event.isCancelled() || mc.player == null || mc.level == null) return;

        Entity hit = mc.hitResult instanceof EntityHitResult ehr ? ehr.getEntity() : null;
        if (!(hit instanceof LivingEntity livingTarget) || !isTargetAllowed(livingTarget)) return;
        if (selectHits.getValue() && livingTarget.hurtTime > 10) return;
        if (ThreadLocalRandom.current().nextDouble() * 100.0 > chance.getValue()) return;

        RotationManager rm = RotationManager.INSTANCE;
        rm.rotationControlClaim.setPriority(this, RotationUtils.Priority.HIGHEST.getValue());
        if (!rm.rotationControlClaim.acquire(this, true)) {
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
            return;
        }

        if (!RotationManager.INSTANCE.rotationControlClaim.isOwnedBy(this)) {
            resetFlick();
            return;
        }

        if (target == null || target.isRemoved() || !target.isAlive()
                || mc.player.distanceTo(target) > 6.0) {
            resetFlick();
            return;
        }

        switch (state) {
            case FLICKING -> {
                stateTicks++;

                // Ensure controller target rotation is active
                if (controller != null) {
                    controller.setTargetRotation(flickYaw, flickPitch);
                    controller.setSpeed(flickSpeed.getValue().floatValue() / 37.5f);
                }

                // Check if flick reached desired orientation or max timeout elapsed
                if (hasReachedFlickRotation() || stateTicks >= 6) {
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

                // Flush choked packets before attacking
                if (blinkArmed) {
                    flushBlink();
                }

                // Perform the attack
                mc.player.swing(InteractionHand.MAIN_HAND);
                mc.gameMode.attack(mc.player, target);
                mc.player.resetAttackStrengthTicker();

                // Finish flick and transition to smooth return
                resetFlick();
            }
            case IDLE -> {}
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

        RotationManager rm = RotationManager.INSTANCE;
        rm.setStrafeInvert(strafeInvert.getValue());
        rm.setCameraMode(mode.getValue() == Mode.CAMERA);

        if (sprintReset.getValue() && mc.player.isSprinting()) {
            mc.player.setSprinting(false);
        }

        if (blink.getValue()) {
            blinkArmed = true;
        }

        // Initialize and bind the adaptive controller for the flick
        controller = new AdaptiveRotationController(rm.getManagedYaw(), rm.getManagedPitch());
        controller.setTargetRotation(flickYaw, flickPitch);
        controller.setSpeed(flickSpeed.getValue().floatValue() / 37.5f);
        controller.setTolerance(2.5f);
        controller.setLinearAcceleration(true);

        rm.setController(controller);
        state = State.FLICKING;
    }

    private float computeFlickOffset() {
        float offset = angle.getValue().floatValue();
        if (strafeInvert.getValue() && mc.player != null && mc.player.input != null) {
            boolean left = mc.player.input.keyPresses.left();
            boolean right = mc.player.input.keyPresses.right();
            if (left && !right) {
                offset = -Math.abs(offset);
            } else if (right && !left) {
                offset = Math.abs(offset);
            }
        }
        if (randomizeOffset.getValue()) {
            float range = randomizeRange.getValue().floatValue();
            if (range > 0.0f) {
                offset += (float) (ThreadLocalRandom.current().nextGaussian() * range * 0.5);
            }
        }
        return Mth.wrapDegrees(offset);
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
        return yawDiff < 8.0f && pitchDiff < 8.0f;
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
            if (FriendManager.INSTANCE.isFriend(p.getGameProfile().name())) return false;
            Teams teams = (Teams) ModuleManager.INSTANCE.getModule(Teams.class);
            if (teams != null && teams.isTeammate(p)) return false;
        }
        return true;
    }

    private void resetFlick() {
        state = State.IDLE;
        target = null;
        stateTicks = 0;
        delayTicks = 0;
        RotationManager rm = RotationManager.INSTANCE;
        rm.setStrafeInvert(false);
        if (controller != null) {
            rm.releaseController(controller);
            controller = null;
        }
        rm.rotationControlClaim.release(this);
        if (blinkArmed) {
            flushBlink();
        }
    }
}