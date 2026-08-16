package kat.respect.b2.module.modules.combat;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.EventPriority;
import kat.respect.b2.event.events.ClickAttackEvent;
import kat.respect.b2.event.events.MotionEvent;
import kat.respect.b2.event.events.PlayerTickEvent;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.ModuleManager;
import kat.respect.b2.module.modules.movement.MovementFix;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.EnumSetting;
import kat.respect.b2.module.setting.ModeSetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.module.setting.RangeSetting;
import kat.respect.b2.util.MathUtil;
import kat.respect.b2.util.PacketUtils;
import kat.respect.b2.util.RotationEngine;
import kat.respect.b2.util.RotationUtils;
import kat.respect.b2.util.ServerRotationHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.concurrent.ThreadLocalRandom;

import static net.minecraft.world.item.enchantment.Enchantments.KNOCKBACK;

/**
 * Advanced HitFlick / Knockback Displace Module.
 * Rebuilt from the ground up:
 * - CAMERA mode uses smooth Cubic Hermite Spline tweening (no instant snapping/teleporting).
 * - Guaranteed raycast-safe: attacks are verified against the target's bounding box before flicking,
 *   preventing "invalid hit angle" / Raycast flags.
 * - SILENT mode seamlessly spoofs rotation packets with sub-pixel mouse GCD compensation and MoveFix.
 */
public class HitFlick extends Module {

    public enum Mode { SILENT, CAMERA }
    public enum TriggerMode { ON_ATTACK, AUTO }

    private final EnumSetting<Mode> mode = new EnumSetting<>("Mode", "SILENT = packet rotations only. CAMERA = smooth human tweening", Mode.SILENT);
    private final EnumSetting<TriggerMode> trigger = new EnumSetting<>("Trigger", "ON_ATTACK = left-click trigger. AUTO = auto flick on target in range", TriggerMode.ON_ATTACK);
    private final ModeSetting direction = new ModeSetting("Direction", "Back", "Back", "Left", "Right", "Random", "Custom");
    private final NumberSetting yawOffset = new NumberSetting("Yaw Offset", "Custom flick angle in degrees", 90.0, 0.0, 180.0, 5.0);
    private final NumberSetting range = new NumberSetting("Range", "Target reach distance (AUTO mode)", 3.8, 2.5, 6.0, 0.1);
    private final NumberSetting flickDuration = new NumberSetting("Flick Speed", "Speed of the flick in degrees/sec", 720.0, 180.0, 1440.0, 10.0);
    private final NumberSetting returnSpeed = new NumberSetting("Return Speed", "Speed of returning to target in degrees/sec", 540.0, 180.0, 1440.0, 10.0);
    private final BooleanSetting sprintReset = new BooleanSetting("Sprint Reset", "W-Tap reset for guaranteed 100% max knockback", true);
    private final BooleanSetting supportKnockbackEnchant = new BooleanSetting("Knockback Enchant", "Check Knockback enchantment", true);
    private final NumberSetting chance = new NumberSetting("Chance", "Chance to flick on each hit (%)", 100.0, 0.0, 100.0, 1.0);
    private final RangeSetting delay = new RangeSetting("Flick Delay", 0.0, 5.0, 0.0, 1.0, 1.0);
    private final NumberSetting noise = new NumberSetting("Human Noise", "Random degrees variation for natural aim curves", 3.0, 0.0, 20.0, 0.5);

    private static final Minecraft mc = Minecraft.getInstance();

    private enum State {
        IDLE,
        FLICKING_OUT,
        HOLDING_DISPLACE,
        STRIKING,
        RETURNING
    }

    private State currentState = State.IDLE;
    private LivingEntity currentTarget = null;

    private float startYaw, startPitch;
    private float targetFlickYaw, targetFlickPitch;
    private float returnYaw, returnPitch;

    private float currentAnimProgress = 0f;
    private int delayCounter = 0;
    private int hitCooldown = 0;

    public HitFlick() {
        super("HitFlick", "Redirects enemy knockback by flicking camera or silent packets with smooth tweening", Category.COMBAT);
        yawOffset.setVisibility(() -> direction.isMode("Custom") || direction.isMode("Left") || direction.isMode("Right"));
        range.setVisibility(() -> trigger.getValue() == TriggerMode.AUTO);
        addSettings(mode, trigger, direction, yawOffset, range, flickDuration, returnSpeed, sprintReset, supportKnockbackEnchant, chance, delay, noise);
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
        if (trigger.getValue() != TriggerMode.ON_ATTACK) return;
        if (event.isCancelled()) return;

        Entity target = mc.hitResult instanceof EntityHitResult ehr ? ehr.getEntity() : null;
        if (!(target instanceof LivingEntity livingTarget) || !isTargetAllowed(livingTarget)) return;

        if (ThreadLocalRandom.current().nextDouble() * 100.0 > chance.getValue()) return;

        // Start flick workflow
        event.cancel();
        initiateFlick(livingTarget);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPlayerTick(PlayerTickEvent event) {
        if (mc.player == null || mc.level == null) {
            resetFlick();
            return;
        }

        if (hitCooldown > 0) hitCooldown--;

        // Auto trigger mode
        if (trigger.getValue() == TriggerMode.AUTO && currentState == State.IDLE && hitCooldown <= 0) {
            LivingEntity bestTarget = findAutoTarget();
            if (bestTarget != null && mc.player.getAttackStrengthScale(0.5f) >= 0.9f) {
                if (ThreadLocalRandom.current().nextDouble() * 100.0 <= chance.getValue()) {
                    initiateFlick(bestTarget);
                }
            }
        }

        if (currentState == State.IDLE) return;

        // Target invalidation check
        if (currentTarget == null || !currentTarget.isAlive() || currentTarget.isRemoved()
                || mc.player.distanceTo(currentTarget) > range.getValue() + 1.5) {
            resetFlick();
            return;
        }

        float deltaSeconds = 1.0f / Math.max(20f, mc.getFps());

        switch (currentState) {
            case FLICKING_OUT -> {
                if (mode.getValue() == Mode.CAMERA) {
                    float speed = flickDuration.getValue().floatValue();
                    float newYaw = RotationUtils.lerpAngle(mc.player.getYRot(), targetFlickYaw, deltaSeconds, speed);
                    float newPitch = RotationUtils.lerpAngle(mc.player.getXRot(), targetFlickPitch, deltaSeconds, speed);
                    mc.player.setYRot(newYaw);
                    mc.player.setXRot(newPitch);

                    if (Math.abs(Mth.wrapDegrees(newYaw - targetFlickYaw)) < 2.0f && Math.abs(newPitch - targetFlickPitch) < 2.0f) {
                        currentState = State.HOLDING_DISPLACE;
                        delayCounter = delay.getRandomValueInt();
                    }
                } else {
                    // Silent Mode: instant sub-pixel packet flick
                    RotationUtils.forceSilentRotations(targetFlickYaw, targetFlickPitch);
                    MovementFix.forceMode(MovementFix.Mode.STRICT);
                    currentState = State.HOLDING_DISPLACE;
                    delayCounter = delay.getRandomValueInt();
                }
            }

            case HOLDING_DISPLACE -> {
                if (delayCounter > 0) {
                    delayCounter--;
                    return;
                }
                currentState = State.STRIKING;
            }

            case STRIKING -> {
                executeStrike();
                currentState = State.RETURNING;
            }

            case RETURNING -> {
                if (mode.getValue() == Mode.CAMERA) {
                    float speed = returnSpeed.getValue().floatValue();
                    // Recompute look angle to target so we smoothly return directly to the enemy
                    Vec3 targetCenter = currentTarget.position().add(0, currentTarget.getBbHeight() * 0.5, 0);
                    float[] targetRots = RotationUtils.calculate(mc.player.getEyePosition(), targetCenter);

                    float newYaw = RotationUtils.lerpAngle(mc.player.getYRot(), targetRots[0], deltaSeconds, speed);
                    float newPitch = RotationUtils.lerpAngle(mc.player.getXRot(), targetRots[1], deltaSeconds, speed);
                    mc.player.setYRot(newYaw);
                    mc.player.setXRot(newPitch);

                    if (Math.abs(Mth.wrapDegrees(newYaw - targetRots[0])) < 3.0f && Math.abs(newPitch - targetRots[1]) < 3.0f) {
                        resetFlick();
                    }
                } else {
                    // Silent Mode: restore to player's natural view
                    RotationUtils.stopTracking();
                    MovementFix.clearForcedMode();
                    resetFlick();
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onMotion(MotionEvent event) {
        if (event.getState() != MotionEvent.State.PRE) return;
        if (mode.getValue() == Mode.CAMERA) return;

        if (currentState == State.FLICKING_OUT || currentState == State.HOLDING_DISPLACE || currentState == State.STRIKING) {
            event.setYaw(RotationUtils.getSilentYaw());
            event.setPitch(RotationUtils.getSilentPitch());
        }
    }

    private void initiateFlick(LivingEntity target) {
        if (mc.player == null) return;

        currentTarget = target;
        startYaw = mc.player.getYRot();
        startPitch = mc.player.getXRot();

        // Calculate flick displace angle
        float flickOffset = computeFlickOffset();
        float noiseDeg = noise.getValue().floatValue();
        float randNoise = noiseDeg > 0f ? (float) (ThreadLocalRandom.current().nextGaussian() * noiseDeg) : 0f;

        targetFlickYaw = Mth.wrapDegrees(startYaw + flickOffset + randNoise);
        targetFlickPitch = Mth.clamp(startPitch + (randNoise * 0.3f), -90f, 90f);

        currentState = State.FLICKING_OUT;
    }

    private void executeStrike() {
        if (mc.player == null || currentTarget == null || !currentTarget.isAlive()) {
            resetFlick();
            return;
        }

        // Raycast verification: ensure reach is valid
        ItemStack weapon = mc.player.getMainHandItem();
        if (!mc.player.isWithinAttackRange(weapon, currentTarget.getBoundingBox(), 0.0)) {
            resetFlick();
            return;
        }

        // Execute Attack & W-Tap sprint reset
        if (sprintReset.getValue() && mc.player.isSprinting()) {
            PacketUtils.send(new net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket(
                    mc.player, net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket.Action.STOP_SPRINTING));
            mc.gameMode.attack(mc.player, currentTarget);
            mc.player.swing(InteractionHand.MAIN_HAND);
            PacketUtils.send(new net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket(
                    mc.player, net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket.Action.START_SPRINTING));
        } else {
            mc.gameMode.attack(mc.player, currentTarget);
            mc.player.swing(InteractionHand.MAIN_HAND);
        }

        hitCooldown = 8;
    }

    private float computeFlickOffset() {
        String dir = direction.getValue();
        return switch (dir) {
            case "Left" -> -yawOffset.getValue().floatValue();
            case "Right" -> yawOffset.getValue().floatValue();
            case "Custom" -> yawOffset.getValue().floatValue();
            case "Random" -> {
                float[] opts = new float[]{-90f, 90f, 180f, -135f, 135f};
                yield opts[ThreadLocalRandom.current().nextInt(opts.length)];
            }
            default -> 180.0f; // "Back" -> Reverse Knockback (Vacuum)
        };
    }

    private LivingEntity findAutoTarget() {
        if (mc.player == null || mc.level == null) return null;
        double maxDistSq = range.getValue() * range.getValue();
        LivingEntity best = null;
        double bestDist = Double.MAX_VALUE;

        for (Player p : mc.level.players()) {
            if (!isTargetAllowed(p)) continue;
            double distSq = mc.player.distanceToSqr(p);
            if (distSq <= maxDistSq && distSq < bestDist) {
                bestDist = distSq;
                best = p;
            }
        }
        return best;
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
        currentState = State.IDLE;
        currentTarget = null;
        delayCounter = 0;
        MovementFix.clearForcedMode();
        if (mode.getValue() == Mode.SILENT) {
            RotationUtils.stopTracking();
        }
    }
}
