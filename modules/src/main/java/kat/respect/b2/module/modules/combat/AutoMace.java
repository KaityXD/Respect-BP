package kat.respect.b2.module.modules.combat;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.MotionEvent;
import kat.respect.b2.mixin.IMinecraftAccessor;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.EnumSetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.module.setting.RangeSetting;
import kat.respect.b2.util.AdaptiveRotationEngine;
import kat.respect.b2.util.MLRotationEngine;
import kat.respect.b2.util.PacketUtils;
import kat.respect.b2.util.RotationHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.Fireworks;
import net.minecraft.world.item.equipment.Equippable;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

public class AutoMace extends Module implements kat.respect.b2.bridge.ReachBridge.Hook {

    public enum Mode { SILENT, LEGIT }
    public enum ShieldMode { NONE, STUN_SLAM, DRAIN }
    public enum AimMode { NORMAL, ML_BASED, ADAPTIVE, SMOOTH, VISIBLE }
    public enum TargetPointMode { CLOSEST, NEAREST_VECTOR, CENTER }

    private final EnumSetting<Mode> mode = new EnumSetting<>("Mode", "Targeting mode", Mode.SILENT);
    private final NumberSetting range = new NumberSetting("Range", "Targeting range", 5.0, 1.0, 10.0, 0.1);
    private final NumberSetting fov = new NumberSetting("FOV", "Targeting field of view limit in degrees (360 = off)", 360.0, 5.0, 360.0, 5.0);
    private final BooleanSetting sameTarget = new BooleanSetting("Same Target", "Slam the shared target locked by other combat modules", false);
    private final EnumSetting<AimMode> aimMode = new EnumSetting<>("Aim Mode", "Rotation mode", AimMode.NORMAL);
    private final EnumSetting<TargetPointMode> targetPointMode = new EnumSetting<>("Aim Point", "Hitbox target point", TargetPointMode.NEAREST_VECTOR);
    private final NumberSetting aimSpeed = new NumberSetting("Aim Speed", "Rotations interpolation speed", 1.0, 0.1, 20.0, 0.1);
    private final NumberSetting adaptiveSpeed = new NumberSetting("Adaptive Speed", "Vape-style adaptive rotation controller speed", 2.0, 0.5, 10.0, 0.1);
    private final EnumSetting<AdaptiveRotationEngine.AccelerationMode> adaptiveAcceleration = new EnumSetting<>("Adaptive Acceleration", "Acceleration profile: moves faster the further you are from the target", AdaptiveRotationEngine.AccelerationMode.CUBIC);
    private final NumberSetting adaptiveTolerance = new NumberSetting("Adaptive Tolerance", "Degrees of error before the adaptive rotation is considered complete", 3.0, 0.5, 10.0, 0.5);
    private final BooleanSetting adaptiveJitter = new BooleanSetting("Adaptive Jitter", "Humanize the adaptive rotation with dual sine jitter", true);

    private final EnumSetting<ShieldMode> shieldMode = new EnumSetting<>("Shield Break", "How to handle shields", ShieldMode.NONE);
    private final BooleanSetting fastStunSlam = new BooleanSetting("Fast Stun Slam", "Perform Axe shield break and Mace swap instantly in the same tick", true);
    private final NumberSetting stunSlamDelay = new NumberSetting("Stun Slam Delay", "Delay between Axe and Mace hit (ms)", 0.0, 0.0, 300.0, 5.0);
    private final BooleanSetting directPackets = new BooleanSetting("Direct Packets", "Bypass vanilla click cooldowns with direct attack packets", true);
    private final NumberSetting minFallDistance = new NumberSetting("Min Fall Distance", "Blocks fallen before attacking", 3.0, 1.0, 10.0, 0.5);
    private final BooleanSetting checkFalling = new BooleanSetting("Check Falling", "Only attack when falling", true);
    private final NumberSetting densityThreshold = new NumberSetting("Density Threshold", "Fall distance to prioritize Density over Breach", 5.0, 1.0, 20.0, 0.5);
    private final RangeSetting reactionDelay = new RangeSetting("Reaction Delay", 0.0, 500.0, 50.0, 150.0, 10.0);
    private final RangeSetting drainClicks = new RangeSetting("Drain Clicks/Tick", 1.0, 20.0, 5.0, 10.0, 1.0);

    private final BooleanSetting autoRocket = new BooleanSetting("Auto Rocket", "Automatically use fireworks to chase and slam targets", false);
    private final BooleanSetting rocketLoop = new BooleanSetting("Rocket Loop", "Loop the rocket dive until target is lost", false);
    private final NumberSetting rocketTargetRange = new NumberSetting("Rocket Target Range", "Max range to search rocket targets", 48.0, 8.0, 128.0, 1.0);
    private final NumberSetting rocketAttackRange = new NumberSetting("Rocket Attack Range", "Range to attack during rocket dive", 4.0, 2.5, 6.0, 0.1);
    private final NumberSetting rocketSnapFov = new NumberSetting("Rocket Snap FOV", "FOV limit for rocket target selection", 360.0, 10.0, 360.0, 1.0);
    private final NumberSetting rocketHeightAboveTarget = new NumberSetting("Rocket Height Above Target", "How high above target to climb", 8.0, 0.0, 30.0, 0.5);
    private final NumberSetting rocketFireworkDelay = new NumberSetting("Rocket Firework Delay", "Min delay between firework uses", 650.0, 100.0, 2500.0, 25.0);
    private final NumberSetting rocketDropDelay = new NumberSetting("Rocket Drop Delay", "Delay between dropping elytra and attacking", 120.0, 0.0, 1000.0, 10.0);
    private final NumberSetting rocketAttackDelay = new NumberSetting("Rocket Attack Delay", "Delay between rocket dive attacks", 100.0, 0.0, 500.0, 10.0);
    private final NumberSetting rocketReequipDelay = new NumberSetting("Rocket Re-equip Delay", "Delay before re-equipping elytra", 150.0, 0.0, 1000.0, 10.0);
    private final NumberSetting rocketGlideDelay = new NumberSetting("Rocket Glide Delay", "Delay before trying to glide", 100.0, 0.0, 1000.0, 10.0);
    private final NumberSetting rocketAimOffset = new NumberSetting("Rocket Aim Offset", "Dive at a point this far in front of the target instead of dead center", 1.5, 0.0, 4.0, 0.1);
    private final BooleanSetting rocketJuice = new BooleanSetting("Rocket Juice", "Reuse remaining firework boost (duration 3) to chain hits without another rocket", true);
    private final BooleanSetting rocketPathfind = new BooleanSetting("Rocket Pathfind", "Steer around blocks blocking the dive path", true);
    private final BooleanSetting rocketRecover = new BooleanSetting("Rocket Recover", "Re-jump and re-glide if you hit the ground mid-combo (ping)", true);

    private final BooleanSetting targetPlayers = new BooleanSetting("Target Players", "Attack players", true);
    private final BooleanSetting targetMobs = new BooleanSetting("Target Mobs", "Attack mobs", false);
    private final BooleanSetting autoSwitch = new BooleanSetting("Auto Switch", "Switch to Mace automatically", true);
    private final BooleanSetting stayOnMace = new BooleanSetting("Stay on Mace", "Keep mace equipped after attack", false);
    private final BooleanSetting swapBackOnHit = new BooleanSetting("Swap Back on Hit", "Restore the previous slot right after the hit instead of waiting to land", true);
    private final BooleanSetting retrySlam = new BooleanSetting("Retry Slam", "Re-attack the target shortly after a mace hit while still falling (mid-air slam combos)", true);
    private final NumberSetting retryDelay = new NumberSetting("Retry Delay", "Delay (ms) after a mace hit before retrying", 250.0, 0.0, 1000.0, 25.0);

    private double fallStartY = -1;
    private boolean isFalling = false;
    private boolean maceHit = false;
    private int savedSlot = -1;
    private long lastMaceHitTime = 0L;
    private long swapBackAt = 0L;

    private static boolean autoAttacking = false;

    private int slamState = 0;
    private long slamTimer = 0L;

    private long targetTime = 0L;
    private boolean wasTargetingLastFrame = false;
    private long currentReactionDelay = 0L;
    private long lastAttackTime = 0L;

    private final MLRotationEngine mlEngine = new MLRotationEngine();
    private final AdaptiveRotationEngine adaptiveEngine = new AdaptiveRotationEngine();

    // DriveMace state
    private static final int DIVE_IDLE = 0;
    private static final int DIVE_BOOST = 1;
    private static final int DIVE_CHASE = 2;
    private static final int DIVE_DROP_ELYTRA = 3;
    private static final int DIVE_ATTACK = 4;
    private static final int DIVE_REEQUIP = 5;
    private static final int DIVE_GLIDE = 6;
    private static final int DIVE_RECOVERY_BOOST = 7;
    private static final int DIVE_CLIMB = 8;
    private static final int DIVE_RECOVER = 9;

    private static final double DIVE_AIM_RESPONSE = 120.0;
    private static final float DIVE_RECOVERY_PITCH = -80.0F;
    private static final long DIVE_GLIDE_START_TIMEOUT = 800L;

    private int diveState = DIVE_IDLE;
    private int diveOriginalSlot = -1;
    private int diveChestSlot = -1;
    private int diveElytraSlot = -1;
    private Entity diveTarget;
    private long diveNextActionTime;
    private long diveLastFireworkTime;
    private long diveLastAimTime;
    private long diveLastAttackTime;
    private long diveGlideStartDeadline;
    private int diveGlideJumpTicks;
    private boolean diveForcingGlideJump;
    private double diveFallStartY = Double.NaN;
    private long rocketJuiceUntil;
    private long recoverStartMs;

    public AutoMace() {
        super("AutoMace", "Automatically attacks with mace when falling (Starware Master)", Category.COMBAT);

        rocketLoop.setVisibility(() -> autoRocket.getValue());
        rocketTargetRange.setVisibility(() -> autoRocket.getValue());
        rocketAttackRange.setVisibility(() -> autoRocket.getValue());
        rocketSnapFov.setVisibility(() -> autoRocket.getValue());
        rocketHeightAboveTarget.setVisibility(() -> autoRocket.getValue());
        rocketFireworkDelay.setVisibility(() -> autoRocket.getValue());
        rocketDropDelay.setVisibility(() -> autoRocket.getValue());
        rocketAttackDelay.setVisibility(() -> autoRocket.getValue());
        rocketReequipDelay.setVisibility(() -> autoRocket.getValue());
        rocketGlideDelay.setVisibility(() -> autoRocket.getValue());
        rocketAimOffset.setVisibility(() -> autoRocket.getValue());
        rocketJuice.setVisibility(() -> autoRocket.getValue());
        rocketPathfind.setVisibility(() -> autoRocket.getValue());
        rocketRecover.setVisibility(() -> autoRocket.getValue());

        adaptiveSpeed.setVisibility(() -> aimMode.getValue() == AimMode.ADAPTIVE || aimMode.getValue() == AimMode.VISIBLE);
        adaptiveAcceleration.setVisibility(() -> aimMode.getValue() == AimMode.ADAPTIVE || aimMode.getValue() == AimMode.VISIBLE);
        adaptiveTolerance.setVisibility(() -> aimMode.getValue() == AimMode.ADAPTIVE || aimMode.getValue() == AimMode.VISIBLE);
        adaptiveJitter.setVisibility(() -> aimMode.getValue() == AimMode.ADAPTIVE || aimMode.getValue() == AimMode.VISIBLE);

        addSettings(mode, range, fov, sameTarget, aimMode, targetPointMode, aimSpeed, adaptiveSpeed, adaptiveAcceleration, adaptiveTolerance, adaptiveJitter, checkFalling, minFallDistance, densityThreshold, autoRocket, rocketLoop, rocketTargetRange, rocketAttackRange, rocketSnapFov, rocketHeightAboveTarget, rocketFireworkDelay, rocketDropDelay, rocketAttackDelay, rocketReequipDelay, rocketGlideDelay, rocketAimOffset, rocketJuice, rocketPathfind, rocketRecover, shieldMode, fastStunSlam, stunSlamDelay, directPackets, reactionDelay, drainClicks, targetPlayers, targetMobs, autoSwitch, stayOnMace, swapBackOnHit, retrySlam, retryDelay);
        kat.respect.b2.bridge.ReachBridge.register(this);
    }

    /**
     * The Range setting is a real reach extension, not just a targeting radius:
     * while AutoMace is on and a mace is in the hotbar, entityInteractionRange
     * (ReachMixin) reports the configured range, so crosshair picks and hits
     * actually connect out to that distance.
     */
    @Override
    public double getActiveReachDistance() {
        if (!isEnabled() || mc.player == null || findAnyMaceSlot() == -1) {
            return 0.0;
        }
        return range.getValue();
    }

    @Override
    public boolean isVerticalCheckEnabled() {
        return false;
    }

    @Override
    protected void onEnable() {
        resetFall();
        resetDive(false);
        savedSlot = -1;
        wasTargetingLastFrame = false;
        lastAttackTime = 0L;
        lastMaceHitTime = 0L;
        swapBackAt = 0L;
        mlEngine.reset();
        adaptiveEngine.reset();
    }

    @Override
    protected void onDisable() {
        if (!stayOnMace.getValue() && savedSlot != -1 && mc.player != null) {
            PacketUtils.setSelectedSlot(savedSlot);
        }
        resetDive(true);
        resetFall();
        lastMaceHitTime = 0L;
        swapBackAt = 0L;
        RotationHandler.clearSilent();
    }

    @EventHandler
    public void onMotion(MotionEvent event) {
        if (event.getState() != MotionEvent.State.PRE) return;
        if (mc.player == null || mc.level == null) return;

        SafeAnchor safeAnchor = kat.respect.b2.module.ModuleManager.INSTANCE.getModule(SafeAnchor.class);
        if (safeAnchor != null && safeAnchor.isEnabled() && safeAnchor.isMacroActive()) {
            return;
        }

        MaceSwap maceSwap = kat.respect.b2.module.ModuleManager.INSTANCE.getModule(MaceSwap.class);
        if (maceSwap != null && maceSwap.isEnabled() && maceSwap.isStunSlamInProgress()) {
            return;
        }

        updateFall();

        // Swap back right after the hit instead of on landing. Each hit re-arms the
        // timer, so a retry combo keeps the mace out until the last hit lands, then
        // the previous slot comes back ~1 tick later. The landing restore in
        // updateFall stays as a fallback (module disabled mid-fall, etc).
        if (swapBackAt != 0L && !stayOnMace.getValue() && savedSlot != -1
                && System.currentTimeMillis() >= swapBackAt) {
            PacketUtils.setSelectedSlot(savedSlot);
            savedSlot = -1;
            swapBackAt = 0L;
        }

        if (autoRocket.getValue()) {
            handleDiveMace();
        } else if (diveState != DIVE_IDLE) {
            resetDive(true);
        }

        if (autoRocket.getValue() && diveState != DIVE_IDLE) {
            return;
        }

        if (findAnyMaceSlot() == -1) {
            wasTargetingLastFrame = false;
            return;
        }

        double fallDist = fallStartY == -1 ? 0 : Math.max(0, fallStartY - mc.player.getY());

        if (!checkFalling.getValue() && maceHit && mc.player.getAttackStrengthScale(0.0F) >= 1.0F) {
            maceHit = false;
            slamState = 0;
        }

        if (checkFalling.getValue()) {
            if (!isFalling || mc.player.getDeltaMovement().y >= -0.1) {
                wasTargetingLastFrame = false;
                return;
            }

            if (fallDist < minFallDistance.getValue().floatValue()) {
                wasTargetingLastFrame = false;
                return;
            }
        }

        Entity target = null;
        if (mode.getValue() == Mode.LEGIT) {
            target = mc.crosshairPickEntity;
            if (!isValidTarget(target)) {
                wasTargetingLastFrame = false;
                return;
            }
        } else {
            target = findOptimalTarget();
            if (target != null) {
                float[] rawRotations = calculateAdvancedRotations(mc.player, target);
                float[] finalRotations;
                float silentSpeed;

                switch (aimMode.getValue()) {
                    case ML_BASED -> {
                        float[] mlResult = mlEngine.computeTick(rawRotations[0], rawRotations[1], mc.player.getYRot(), mc.player.getXRot());
                        finalRotations = applyGCDMouseFix(mc.player.getYRot(), mc.player.getXRot(), mlResult[0], mlResult[1]);
                        silentSpeed = mlResult[2] * aimSpeed.getValue().floatValue();
                    }
                    case ADAPTIVE -> {
                        // Vape/Kat adaptive rotation controller: acceleration profile,
                        // tolerance and dual-sine jitter, GCD-quantized to mouse steps.
                        // 60 iterations converges within the tick for a reliable slam.
                        Vec3 aimPoint = computeAimPoint(mc.player, target);
                        configureAdaptiveEngine();
                        if (!wasTargetingLastFrame) {
                            adaptiveEngine.setCurrentYaw(mc.player.getYRot());
                            adaptiveEngine.setCurrentPitch(mc.player.getXRot());
                        }
                        adaptiveEngine.setWorldTarget(aimPoint.x, aimPoint.y, aimPoint.z);
                        adaptiveEngine.update(60);
                        finalRotations = new float[]{adaptiveEngine.getCurrentYaw(), adaptiveEngine.getCurrentPitch()};
                        silentSpeed = 10.0f;
                    }
                    case VISIBLE -> {
                        // Actually turns the player's view (legit look) using the same
                        // adaptive controller, stepped smoothly by Aim Speed.
                        Vec3 aimPoint = computeAimPoint(mc.player, target);
                        configureAdaptiveEngine();
                        if (!wasTargetingLastFrame) {
                            adaptiveEngine.setCurrentYaw(mc.player.getYRot());
                            adaptiveEngine.setCurrentPitch(mc.player.getXRot());
                        }
                        adaptiveEngine.setWorldTarget(aimPoint.x, aimPoint.y, aimPoint.z);
                        int iterations = Math.max(1, Math.round(aimSpeed.getValue().floatValue() * 3.0f));
                        adaptiveEngine.update(iterations);
                        float visibleYaw = adaptiveEngine.getCurrentYaw();
                        float visiblePitch = adaptiveEngine.getCurrentPitch();
                        mc.player.setYRot(visibleYaw);
                        mc.player.yRotO = adaptiveEngine.getPreviousYaw();
                        mc.player.setXRot(visiblePitch);
                        mc.player.xRotO = adaptiveEngine.getPreviousPitch();
                        finalRotations = new float[]{visibleYaw, visiblePitch};
                        silentSpeed = 10.0f;
                    }
                    case SMOOTH -> {
                        // Classic smooth-damp pull (old AimAssist feel): the silent
                        // rotation converges over ticks at Aim Speed instead of snapping.
                        finalRotations = applyGCDMouseFix(mc.player.getYRot(), mc.player.getXRot(), rawRotations[0], rawRotations[1]);
                        silentSpeed = aimSpeed.getValue().floatValue();
                    }
                    default -> {
                        finalRotations = applyGCDMouseFix(mc.player.getYRot(), mc.player.getXRot(), rawRotations[0], rawRotations[1]);
                        silentSpeed = aimSpeed.getValue().floatValue();
                    }
                }

                // Silent module mode normally snaps instantly — unless the selected
                // aim mode is explicitly smooth (SMOOTH keeps its damp, ADAPTIVE and
                // VISIBLE carry their own engine output).
                if (mode.getValue() == Mode.SILENT
                        && aimMode.getValue() != AimMode.SMOOTH
                        && aimMode.getValue() != AimMode.ADAPTIVE
                        && aimMode.getValue() != AimMode.VISIBLE) {
                    silentSpeed = 10.0f;
                }
                RotationHandler.setSilent(finalRotations[0], finalRotations[1], silentSpeed);

                // Verify cone deviation
                float silentYaw = RotationHandler.getSilentYaw();
                float silentPitch = RotationHandler.getSilentPitch();
                float yawDeviation = Math.abs(RotationHandler.getAngleDifference(silentYaw, rawRotations[0]));
                float pitchDeviation = Math.abs(silentPitch - rawRotations[1]);

                boolean aimed = (yawDeviation <= 55.0f && pitchDeviation <= 55.0f) || silentSpeed >= 9.9f || mode.getValue() == Mode.SILENT;
                if (!aimed) {
                    return;
                }
            } else {
                wasTargetingLastFrame = false;
                return;
            }
        }

        if (target != null) {
            if (!wasTargetingLastFrame) {
                targetTime = System.currentTimeMillis();
                currentReactionDelay = (long) (reactionDelay.getMinValue() + Math.random() * (reactionDelay.getMaxValue() - reactionDelay.getMinValue()));
                wasTargetingLastFrame = true;
            }

            // Retry gate: after a mid-air slam hit the target keeps falling with us and
            // maceHit blocks re-attacking until landing. Once the retry delay has passed
            // (and the attack cooldown is back), clear maceHit so handleMaceAttack chains
            // another slam hit from the current fall. Same effect as detecting the fall
            // distance reset, without needing to.
            if (maceHit && retrySlam.getValue()
                    && isFalling && mc.player.getDeltaMovement().y < -0.1
                    && fallDist >= minFallDistance.getValue().floatValue()
                    && mc.player.getAttackStrengthScale(0.0F) >= 0.9F
                    && System.currentTimeMillis() - lastMaceHitTime >= retryDelay.getValue().longValue()) {
                maceHit = false;
                slamState = 0;
            }

            if (System.currentTimeMillis() - targetTime >= currentReactionDelay) {
                handleMaceAttack(target, fallDist);
            }
        }
    }

    private float[] applyGCDMouseFix(float currentYaw, float currentPitch, float targetYaw, float targetPitch) {
        float sens = mc.options.sensitivity().get().floatValue() * 0.6F + 0.2F;
        float gcd = sens * sens * sens * 1.2F;
        float finalYaw = currentYaw + Math.round((targetYaw - currentYaw) / gcd) * gcd;
        float finalPitch = currentPitch + Math.round((targetPitch - currentPitch) / gcd) * gcd;
        finalPitch = Math.max(-90.0F, Math.min(90.0F, finalPitch));
        return new float[]{finalYaw, finalPitch};
    }

    private float[] calculateAdvancedRotations(Player player, Entity entity) {
        Vec3 targetPoint = computeAimPoint(player, entity);
        Vec3 eyes = player.getEyePosition();

        double diffX = targetPoint.x - eyes.x;
        double diffY = targetPoint.y - eyes.y;
        double diffZ = targetPoint.z - eyes.z;
        double hypotenuse = Math.sqrt(diffX * diffX + diffZ * diffZ);

        float yaw = (float) (Math.atan2(diffZ, diffX) * 180.0D / Math.PI) - 90.0F;
        float pitch = (float) -(Math.atan2(diffY, hypotenuse) * 180.0D / Math.PI);

        return new float[]{yaw, pitch};
    }

    private Vec3 computeAimPoint(Player player, Entity entity) {
        AABB boundingBox = entity.getBoundingBox();
        Vec3 eyes = player.getEyePosition();
        Vec3 targetPoint = null;

        switch (targetPointMode.getValue()) {
            case CENTER:
                targetPoint = new Vec3(entity.getX(), entity.getY() + (entity.getBbHeight() / 2.0D), entity.getZ());
                break;
            case NEAREST_VECTOR:
                float currentYaw = RotationHandler.isSilentActive() ? RotationHandler.getSilentYaw() : player.getYRot();
                float currentPitch = RotationHandler.isSilentActive() ? RotationHandler.getSilentPitch() : player.getXRot();

                float f = Mth.cos(-currentYaw * 0.017453292F - (float) Math.PI);
                float f1 = Mth.sin(-currentYaw * 0.017453292F - (float) Math.PI);
                float f2 = -Mth.cos(-currentPitch * 0.017453292F);
                float f3 = Mth.sin(-currentPitch * 0.017453292F);

                Vec3 lookVec = new Vec3(f1 * f2, f3, f * f2);

                double maxT = range.getValue();
                double step = maxT / 15.0;
                double bestDistSq = Double.MAX_VALUE;

                for (int i = 0; i <= 15; i++) {
                    double t = i * step;
                    Vec3 rayPoint = eyes.add(lookVec.scale(t));

                    double clampedX = Math.max(boundingBox.minX, Math.min(rayPoint.x, boundingBox.maxX));
                    double clampedY = Math.max(boundingBox.minY, Math.min(rayPoint.y, boundingBox.maxY));
                    double clampedZ = Math.max(boundingBox.minZ, Math.min(rayPoint.z, boundingBox.maxZ));

                    Vec3 boxPoint = new Vec3(clampedX, clampedY, clampedZ);

                    double dSq = rayPoint.distanceToSqr(boxPoint);
                    if (dSq < bestDistSq) {
                        bestDistSq = dSq;
                        targetPoint = boxPoint;
                    }
                }
                break;
            case CLOSEST:
            default:
                double minX = Math.max(boundingBox.minX, Math.min(eyes.x, boundingBox.maxX));
                double minY = Math.max(boundingBox.minY, Math.min(eyes.y, boundingBox.maxY));
                double minZ = Math.max(boundingBox.minZ, Math.min(eyes.z, boundingBox.maxZ));
                targetPoint = new Vec3(minX, minY, minZ);
                break;
        }

        if (targetPoint == null || !player.hasLineOfSight(entity)) {
            targetPoint = new Vec3(entity.getX(), entity.getY() + (entity.getBbHeight() * 0.75D), entity.getZ());
        }

        return targetPoint;
    }

    private void configureAdaptiveEngine() {
        adaptiveEngine.setSpeed(adaptiveSpeed.getValue().floatValue());
        adaptiveEngine.setTolerance(adaptiveTolerance.getValue().floatValue());
        adaptiveEngine.setAccelerationMode(adaptiveAcceleration.getValue());
        adaptiveEngine.setJitterEnabled(adaptiveJitter.getValue());
        adaptiveEngine.setClampStepToRemaining(true);
        adaptiveEngine.setScaleAxesProportionally(true);
    }

    private void updateFall() {
        boolean onGround = mc.player.onGround();
        double currentY = mc.player.getY();
        double yVel = mc.player.getDeltaMovement().y;

        if (onGround) {
            if (isFalling) {
                resetFall();
            }
            // Landing fallback: the hit-triggered swap already fired on the hit tick
            // (swapBackOnHit), this only catches stragglers (slot change raced, etc).
            if (!stayOnMace.getValue() && savedSlot != -1) {
                PacketUtils.setSelectedSlot(savedSlot);
                savedSlot = -1;
                swapBackAt = 0L;
            }
            return;
        }

        if (fallStartY == -1 || currentY > fallStartY) {
            fallStartY = currentY;
        }

        if (yVel > 0.05) {
            // Player is ascending (e.g. launched by Wind Burst, Wind Charge, or jump)
            if (maceHit) {
                maceHit = false;
                slamState = 0;
                wasTargetingLastFrame = false;
            }
        } else if (yVel < -0.05) {
            if (!isFalling) {
                isFalling = true;
                maceHit = false;
                slamState = 0;
            }
        }
    }

    private void resetFall() {
        isFalling = false;
        fallStartY = -1;
        maceHit = false;
        slamState = 0;
    }

    private void executeAttack(Entity target) {
        autoAttacking = true;
        try {
            if (mc.gameMode != null && mc.player != null) {
                mc.gameMode.attack(mc.player, target);
                mc.player.swing(InteractionHand.MAIN_HAND);
            }
        } finally {
            autoAttacking = false;
        }
    }

    /** True while AutoMace's own attack is in flight — other modules must not react to it. */
    public static boolean isAutoAttacking() {
        return autoAttacking;
    }

    /** True while AutoMace is in the middle of a fall slam — mid-air ownership check for MaceSwap/ShieldStun. */
    public boolean isFallSlamActive() {
        if (mc.player == null) return false;
        if (mc.player.onGround() || mc.player.getDeltaMovement().y >= -0.1) return false;
        double fallDist = fallStartY == -1 ? 0 : Math.max(0, fallStartY - mc.player.getY());
        return fallDist >= minFallDistance.getValue().floatValue();
    }

    private void handleMaceAttack(Entity target, double fallDist) {
        if (mc.gameMode == null) return;

        boolean targetBlocking = target instanceof LivingEntity && ((LivingEntity) target).isBlocking();

        if ((targetBlocking || slamState > 0) && shieldMode.getValue() == ShieldMode.STUN_SLAM) {
            int axeSlot = findAxeSlot();
            if (axeSlot != -1 && autoSwitch.getValue()) {
                if (slamState == 0) {
                    if (savedSlot == -1) savedSlot = PacketUtils.getSelectedSlot();
                    PacketUtils.setSelectedSlot(axeSlot);
                    executeAttack(target);

                    slamState = 1;
                    slamTimer = System.currentTimeMillis();

                    if (fastStunSlam.getValue()) {
                        // Instant swap & slam in the same tick
                        switchToAppropriateMace(fallDist);
                        executeAttack(target);
                        slamState = 2;
                        registerMaceHit();
                    }
                    return;
                } else if (slamState == 1) {
                    if (System.currentTimeMillis() - slamTimer >= stunSlamDelay.getValue().longValue()) {
                        switchToAppropriateMace(fallDist);
                        executeAttack(target);
                        slamState = 2;
                        registerMaceHit();
                    }
                    return;
                } else if (slamState == 2) {
                    return;
                }
            }
        }

        if (targetBlocking && shieldMode.getValue() == ShieldMode.DRAIN) {
            if (savedSlot == -1) savedSlot = PacketUtils.getSelectedSlot();
            if (autoSwitch.getValue()) switchToAppropriateMace(fallDist);

            int clicks = (int) (drainClicks.getMinValue() + Math.random() * (drainClicks.getMaxValue() - drainClicks.getMinValue()));
            for (int i = 0; i < clicks; i++) {
                mc.gameMode.attack(mc.player, target);
                mc.player.swing(InteractionHand.MAIN_HAND);
            }
            registerMaceHit();
            return;
        }

        if (!hasMace() && !maceHit) {
            if (savedSlot == -1) savedSlot = PacketUtils.getSelectedSlot();
            if (autoSwitch.getValue()) {
                switchToAppropriateMace(fallDist);
            }
        }

        if (hasMace() && !maceHit) {
            executeAttack(target);
            registerMaceHit();
        }
    }

    /**
     * Marks a mace hit as done and arms the swap-back timer. Every hit re-arms it,
     * so the previous slot is restored ~50ms after the LAST hit of a retry combo —
     * "swap back the second it hit", not when the ground does it for us.
     */
    private void registerMaceHit() {
        maceHit = true;
        long now = System.currentTimeMillis();
        lastMaceHitTime = now;
        if (!stayOnMace.getValue() && swapBackOnHit.getValue()) {
            swapBackAt = now + 50L;
        }
    }

    private boolean hasMace() {
        if (mc.player == null) return false;
        ItemStack held = mc.player.getInventory().getItem(PacketUtils.getSelectedSlot());
        return !held.isEmpty() && held.is(Items.MACE);
    }

    public ShieldMode getShieldMode() {
        return shieldMode.getValue();
    }

    private int findAxeSlot() {
        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.player.getInventory().getItem(i);
            if (stack.getItem() instanceof AxeItem) {
                return i;
            }
        }
        return -1;
    }

    private void switchToAppropriateMace(double fallDistance) {
        boolean useDensity = fallDistance >= densityThreshold.getValue().floatValue();
        int primarySlot = useDensity ? findEnchantedMaceSlot("density") : findEnchantedMaceSlot("breach");
        int secondarySlot = useDensity ? findEnchantedMaceSlot("breach") : findEnchantedMaceSlot("density");

        int targetSlot = primarySlot != -1 ? primarySlot : (secondarySlot != -1 ? secondarySlot : findAnyMaceSlot());

        if (targetSlot != -1) {
            PacketUtils.setSelectedSlot(targetSlot);
        }
    }

    private int findEnchantedMaceSlot(String enchantKey) {
        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.player.getInventory().getItem(i);
            if (!stack.isEmpty() && stack.getItem() == Items.MACE) {
                var enchants = stack.getEnchantments();
                if (enchants != null) {
                    String str = enchants.toString().toLowerCase();
                    if (str.contains(enchantKey.toLowerCase())) {
                        return i;
                    }
                    for (var entry : enchants.entrySet()) {
                        String keyName = entry.getKey().getRegisteredName().toLowerCase();
                        if (keyName.contains(enchantKey.toLowerCase())) {
                            return i;
                        }
                    }
                }
            }
        }
        return -1;
    }

    private int findAnyMaceSlot() {
        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.player.getInventory().getItem(i);
            if (stack.getItem() == Items.MACE) {
                return i;
            }
        }
        return -1;
    }

    private int findRocketSlot() {
        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.player.getInventory().getItem(i);
            if (!stack.isEmpty() && stack.getItem() == Items.FIREWORK_ROCKET) {
                return i;
            }
        }
        return -1;
    }

    private boolean isValidTarget(Entity entity) {
        if (entity == null || entity == mc.player || entity == mc.getCameraEntity()) return false;
        if (!(entity instanceof LivingEntity living) || !living.isAlive()) return false;
        if (mc.player.distanceTo(entity) > range.getValue()) return false;

        if (entity instanceof Player p) {
            if (!targetPlayers.getValue()) return false;
            if (p.isCreative() || p.isSpectator()) return false;
            if (kat.respect.b2.friend.FriendManager.INSTANCE.isFriend(p.getGameProfile().name())) return false;
            kat.respect.b2.module.modules.misc.Teams teams = (kat.respect.b2.module.modules.misc.Teams) kat.respect.b2.module.ModuleManager.INSTANCE.getModule(kat.respect.b2.module.modules.misc.Teams.class);
            if (teams != null && teams.isTeammate(p)) return false;
            return true;
        } else {
            if (!targetMobs.getValue()) return false;
            return true;
        }
    }

    private Entity findOptimalTarget() {
        if (sameTarget.getValue()) {
            Entity synced = kat.respect.b2.util.TargetSync.get();
            if (isValidTarget(synced)) {
                kat.respect.b2.util.TargetSync.set(synced);
                return synced;
            }
        }

        double maxRange = range.getValue();
        double bestDistSq = maxRange * maxRange;
        Entity best = null;

        for (Entity entity : mc.level.getEntities(mc.player, mc.player.getBoundingBox().inflate(maxRange))) {
            if (!isValidTarget(entity)) continue;
            double distSq = mc.player.distanceToSqr(entity);
            if (distSq < bestDistSq && mc.player.hasLineOfSight(entity)) {
                if (fov.getValue() < 360.0) {
                    float[] rot = calculateAdvancedRotations(mc.player, entity);
                    float yawDiff = Math.abs(RotationHandler.getAngleDifference(rot[0], mc.player.getYRot()));
                    float pitchDiff = Math.abs(rot[1] - mc.player.getXRot());
                    if (Math.hypot(yawDiff, pitchDiff) > fov.getValue() / 2.0) continue;
                }
                bestDistSq = distSq;
                best = entity;
            }
        }
        if (best != null) {
            kat.respect.b2.util.TargetSync.set(best);
        }
        return best;
    }

    // ==================== DriveMace Auto Rocket ====================

    private void handleDiveMace() {
        if (mc.player == null || mc.level == null || mc.gameMode == null) {
            resetDive(false);
            return;
        }

        tickDiveGlideJump();

        if (diveState == DIVE_IDLE) {
            if (readyToDive()) {
                startDive();
            }
            return;
        }

        if (mc.screen != null || mc.player.isUsingItem()) {
            return;
        }

        tickDiveFallStart();

        // Rocket Juice is consumed when we collide with the entity or hit the ground
        if (mc.player.onGround() || (diveTarget != null && distanceTo(diveTarget) < 1.2)) {
            rocketJuiceUntil = 0L;
        }

        tickDiveState();

        if (shouldAimAtTarget() && diveTarget != null && validRocketTarget(diveTarget)) {
            snapTo(diveTarget);
        }
    }

    private boolean readyToDive() {
        return mc.player != null
                && mc.level != null
                && mc.gameMode != null
                && mc.screen == null
                && !mc.player.isUsingItem()
                && !mc.player.onGround()
                && mc.player.isFallFlying()
                && mc.player.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA);
    }

    private void startDive() {
        if (!readyToDive()) {
            resetDive(false);
            return;
        }

        diveTarget = findRocketTarget();
        if (diveTarget == null) {
            resetDive(false);
            return;
        }

        diveOriginalSlot = PacketUtils.getSelectedSlot();
        diveChestSlot = findChestArmorSlot();
        if (diveChestSlot == -1 || findRocketSlot() == -1 || findDiveMaceSlot() == -1) {
            resetDive(false);
            return;
        }

        diveFallStartY = mc.player.getY();
        diveState = DIVE_BOOST;
        diveNextActionTime = 0L;
        tickDiveState();
    }

    private void tickDiveState() {
        long now = System.currentTimeMillis();
        if (now < diveNextActionTime) {
            return;
        }

        if (!validRocketTarget(diveTarget)) {
            if (rocketLoop.getValue()) {
                diveState = DIVE_IDLE;
                startDive();
            } else {
                resetDive(true);
            }
            return;
        }

        if (diveState == DIVE_BOOST) {
            if (!boostUp(now)) {
                resetDive(true);
                return;
            }
            diveState = DIVE_CLIMB;
            diveNextActionTime = now + rocketDropDelay.getValue().longValue();
            return;
        }

        if (diveState == DIVE_CLIMB) {
            if (!mc.player.isFallFlying()) {
                resetDive(true);
                return;
            }
            if (mode.getValue() == Mode.SILENT) {
                RotationHandler.setSilent(mc.player.getYRot(), DIVE_RECOVERY_PITCH, 10.0f);
            } else {
                mc.player.setXRot(DIVE_RECOVERY_PITCH);
            }
            if (mc.player.getY() >= climbHeight() || now - diveLastFireworkTime < rocketFireworkDelay.getValue().longValue()) {
                if (mc.player.getY() >= climbHeight()) {
                    diveFallStartY = mc.player.getY();
                    diveState = DIVE_CHASE;
                }
                return;
            }
            if (!boostUp(now)) {
                resetDive(true);
            }
            return;
        }

        if (diveState == DIVE_CHASE) {
            if (!mc.player.isFallFlying()) {
                // Ping can make us touch the ground mid-dive, which kills the glide.
                // Instead of ending the combo, hop back up and re-glide.
                if (tryRecoverGround(now)) {
                    return;
                }
                resetDive(true);
                return;
            }
            if (distanceTo(diveTarget) <= rocketAttackRange.getValue() && diveFallDistance() >= minFallDistance.getValue()) {
                diveState = DIVE_DROP_ELYTRA;
            }
            return;
        }

        if (diveState == DIVE_DROP_ELYTRA) {
            if (!dropElytra()) {
                resetDive(true);
                return;
            }
            diveState = DIVE_ATTACK;
            diveNextActionTime = now + rocketAttackDelay.getValue().longValue();
            return;
        }

        if (diveState == DIVE_ATTACK) {
            if (distanceTo(diveTarget) > rocketAttackRange.getValue() + 1.0 || diveFallDistance() < minFallDistance.getValue()) {
                resetDive(true);
                return;
            }
            if (!switchDiveMace() || !diveAttack(diveTarget)) {
                resetDive(true);
                return;
            }
            // Wind Burst bounced us back up and the rocket still has juice left —
            // chain another dive hit instead of re-equipping immediately.
            if (rocketJuice.getValue()
                    && now < rocketJuiceUntil
                    && !mc.player.onGround()
                    && mc.player.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA)) {
                diveState = DIVE_CHASE;
                return;
            }
            diveState = DIVE_REEQUIP;
            diveNextActionTime = now + rocketReequipDelay.getValue().longValue();
            return;
        }

        if (diveState == DIVE_REEQUIP) {
            if (!reequipElytra()) {
                resetDive(true);
                return;
            }
            diveState = DIVE_GLIDE;
            diveNextActionTime = now + rocketGlideDelay.getValue().longValue();
            return;
        }

        if (diveState == DIVE_GLIDE) {
            if (!startGlide(now)) {
                if (now > diveGlideStartDeadline) {
                    resetDive(true);
                }
                return;
            }
            if (rocketLoop.getValue()) {
                diveState = DIVE_RECOVERY_BOOST;
                diveNextActionTime = now + rocketGlideDelay.getValue().longValue();
            } else {
                resetDive(true);
            }
            return;
        }

        if (diveState == DIVE_RECOVERY_BOOST) {
            if (!startGlide(now)) {
                if (tryRecoverGround(now)) {
                    return;
                }
                if (now > diveGlideStartDeadline) {
                    resetDive(true);
                }
                return;
            }
            if (!boostUp(now)) {
                resetDive(true);
                return;
            }
            diveState = DIVE_CLIMB;
            diveNextActionTime = now + rocketDropDelay.getValue().longValue();
            return;
        }

        if (diveState == DIVE_RECOVER) {
            if (now - recoverStartMs > 1500L) {
                resetDive(true);
                return;
            }
            if (mc.player.onGround()) {
                mc.player.jumpFromGround();
                diveGlideJumpTicks = Math.max(diveGlideJumpTicks, 2);
                diveForcingGlideJump = true;
                return;
            }
            if (mc.player.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA) && startGlide(now)) {
                // Airborne and gliding again — resume the combo
                if (rocketJuice.getValue() && now < rocketJuiceUntil) {
                    diveState = DIVE_CLIMB;
                } else {
                    diveState = DIVE_RECOVERY_BOOST;
                }
                diveNextActionTime = now + rocketGlideDelay.getValue().longValue();
            } else if (now > diveGlideStartDeadline && diveGlideStartDeadline != 0L) {
                resetDive(true);
            }
        }
    }

    private boolean tryRecoverGround(long now) {
        if (!rocketRecover.getValue()) {
            return false;
        }
        if (!mc.player.onGround()) {
            return false;
        }
        if (!mc.player.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA)) {
            return false;
        }
        diveState = DIVE_RECOVER;
        recoverStartMs = now;
        diveGlideStartDeadline = now + DIVE_GLIDE_START_TIMEOUT;
        return true;
    }

    private boolean boostUp(long now) {
        if (mode.getValue() == Mode.SILENT) {
            RotationHandler.setSilent(mc.player.getYRot(), DIVE_RECOVERY_PITCH, 10.0f);
        } else {
            mc.player.setXRot(DIVE_RECOVERY_PITCH);
        }
        // Rocket Juice: a duration-3 rocket keeps boosting for a while after firing.
        // If we never flew into the target (offset aim), the remaining juice still pushes
        // us, so we can keep climbing without wasting another rocket.
        if (rocketJuice.getValue() && now < rocketJuiceUntil) {
            return true;
        }
        return useFirework(now);
    }

    private double climbHeight() {
        return diveTarget == null ? mc.player.getY() : diveTarget.getY() + rocketHeightAboveTarget.getValue();
    }

    private boolean useFirework(long now) {
        int fireworkSlot = findRocketSlot();
        if (fireworkSlot == -1) {
            return false;
        }
        ItemStack stack = mc.player.getInventory().getItem(fireworkSlot);
        selectDiveSlot(fireworkSlot);
        boolean accepted = mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND).consumesAction();
        if (accepted) {
            mc.player.swing(InteractionHand.MAIN_HAND);
            diveLastFireworkTime = now;
            rocketJuiceUntil = now + rocketJuiceMs(stack);
        }
        return accepted;
    }

    private long rocketJuiceMs(ItemStack rocket) {
        // Vanilla lifetime: (flightDuration + 1) * 10 ticks + small random. Keep a safety margin.
        int flightDuration = 1;
        Fireworks fireworks = rocket.get(DataComponents.FIREWORKS);
        if (fireworks != null) {
            flightDuration = Math.max(1, fireworks.flightDuration());
        }
        return Math.max(250L, ((flightDuration + 1L) * 10L - 5L) * 50L);
    }

    private boolean dropElytra() {
        if (!mc.player.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA)) {
            return true;
        }
        if (diveChestSlot == -1 || !isChestArmor(mc.player.getInventory().getItem(diveChestSlot))) {
            diveChestSlot = findChestArmorSlot();
        }
        if (diveChestSlot == -1) {
            return false;
        }
        selectDiveSlot(diveChestSlot);
        boolean accepted = mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND).consumesAction();
        if (accepted) {
            mc.player.swing(InteractionHand.MAIN_HAND);
            diveElytraSlot = diveChestSlot;
        }
        return accepted;
    }

    private boolean switchDiveMace() {
        int slot = findDiveMaceSlot();
        if (slot == -1) {
            return false;
        }
        selectDiveSlot(slot);
        return mc.player.getMainHandItem().is(Items.MACE);
    }

    private boolean diveAttack(Entity entity) {
        long now = System.currentTimeMillis();
        if (now - diveLastAttackTime < rocketAttackDelay.getValue().longValue()) {
            return false;
        }
        executeAttack(entity);
        diveLastAttackTime = now;
        return true;
    }

    private boolean reequipElytra() {
        if (mc.player.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA)) {
            return true;
        }
        if (diveElytraSlot == -1 || !mc.player.getInventory().getItem(diveElytraSlot).is(Items.ELYTRA)) {
            diveElytraSlot = findDiveElytraSlot();
        }
        if (diveElytraSlot == -1) {
            return false;
        }
        selectDiveSlot(diveElytraSlot);
        boolean accepted = mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND).consumesAction();
        if (accepted) {
            mc.player.swing(InteractionHand.MAIN_HAND);
        }
        return accepted;
    }

    private boolean startGlide(long now) {
        if (mc.player.onGround() || !mc.player.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA)) {
            return false;
        }
        if (mc.player.isFallFlying()) {
            diveGlideStartDeadline = 0L;
            return true;
        }
        if (diveGlideStartDeadline == 0L) {
            diveGlideStartDeadline = now + DIVE_GLIDE_START_TIMEOUT;
        }
        if (now > diveGlideStartDeadline) {
            return false;
        }
        diveGlideJumpTicks = Math.max(diveGlideJumpTicks, 2);
        diveForcingGlideJump = true;
        mc.options.keyJump.setDown(true);
        return false;
    }

    private void tickDiveGlideJump() {
        if (diveGlideJumpTicks > 0) {
            mc.options.keyJump.setDown(true);
            diveGlideJumpTicks--;
        } else if (diveForcingGlideJump) {
            mc.options.keyJump.setDown(false);
            diveForcingGlideJump = false;
        }
    }

    private boolean shouldAimAtTarget() {
        return diveState != DIVE_IDLE
                && diveState != DIVE_GLIDE
                && diveState != DIVE_RECOVERY_BOOST
                && diveState != DIVE_CLIMB;
    }

    private Entity findRocketTarget() {
        Entity best = null;
        double bestScore = Double.MAX_VALUE;
        // AABB-bounded query: entitiesForRendering() iterates every entity in the loaded
        // world, and the line-of-sight raycast below is per entity — full-world scan every
        // tick on the main thread tanks FPS on any busy server.
        double rocketRange = rocketTargetRange.getValue();
        for (Entity entity : mc.level.getEntities(mc.player, mc.player.getBoundingBox().inflate(rocketRange))) {
            if (!validRocketTarget(entity) || !mc.player.hasLineOfSight(entity)) {
                continue;
            }
            double distance = distanceTo(entity);
            if (distance > rocketRange) {
                continue;
            }
            float[] rotation = rotationTo(aimPoint(entity));
            double fovDistance = Math.hypot(yawDistance(rotation[0], mc.player.getYRot()),
                    rotation[1] - mc.player.getXRot());
            if (rocketSnapFov.getValue() < 360.0 && fovDistance > rocketSnapFov.getValue() / 2.0) {
                continue;
            }
            double score = distance + fovDistance * 0.75;
            if (score < bestScore) {
                bestScore = score;
                best = entity;
            }
        }
        return best;
    }

    private boolean validRocketTarget(Entity entity) {
        if (entity == null || entity == mc.player || entity == mc.getCameraEntity()) return false;
        if (!(entity instanceof LivingEntity living) || !living.isAlive()) return false;
        if (mc.player.distanceTo(entity) > rocketTargetRange.getValue()) return false;
        if (!mc.player.hasLineOfSight(entity)) return false;

        if (entity instanceof Player) {
            return targetPlayers.getValue();
        } else {
            return targetMobs.getValue();
        }
    }

    private Vec3 aimPoint(Entity entity) {
        AABB box = entity.getBoundingBox();
        double aimY = Mth.clamp(entity.getEyeY() - 0.2, box.minY + 0.1, box.maxY - 0.1);
        return new Vec3((box.minX + box.maxX) * 0.5, aimY, (box.minZ + box.maxZ) * 0.5);
    }

    private float[] rotationTo(Vec3 position) {
        Vec3 difference = position.subtract(mc.player.getEyePosition());
        double horizontal = Math.sqrt(difference.x * difference.x + difference.z * difference.z);
        float yaw = (float) Math.toDegrees(Math.atan2(difference.z, difference.x)) - 90.0F;
        float pitch = (float) -Math.toDegrees(Math.atan2(difference.y, horizontal));
        return new float[]{yaw, Mth.clamp(pitch, -90.0F, 90.0F)};
    }

    private void snapTo(Entity entity) {
        float[] rotation = rotationTo(diveAimPoint(entity));
        if (rocketPathfind.getValue()) {
            rotation = steerAroundBlocks(rotation);
        }
        long now = System.nanoTime();
        double delta = diveLastAimTime == 0L ? 0.016 : Math.min(0.1, (now - diveLastAimTime) / 1.0E9);
        float yawDiff = yawDistance(rotation[0], mc.player.getYRot());
        float pitchDiff = rotation[1] - mc.player.getXRot();
        float blend = Mth.clamp((float) (1.0 - Math.exp(-DIVE_AIM_RESPONSE * delta)), 0.0F, 1.0F);
        float newYaw = mc.player.getYRot() + yawDiff * blend;
        float newPitch = Mth.clamp(mc.player.getXRot() + pitchDiff * blend, -90.0F, 90.0F);
        if (mode.getValue() == Mode.SILENT) {
            RotationHandler.setSilent(newYaw, newPitch, 10.0f);
        } else {
            mc.player.setYRot(newYaw);
            mc.player.setXRot(newPitch);
            mc.player.yRotO = newYaw;
            mc.player.xRotO = newPitch;
        }
        diveLastAimTime = now;
    }

    /**
     * Aim offset: dive at a point next to the target instead of dead center.
     * Flying straight into the entity consumes the firework boost (rocket juice);
     * offsetting keeps the boost alive so it can carry the follow-up hits.
     */
    private Vec3 diveAimPoint(Entity entity) {
        Vec3 center = aimPoint(entity);
        double offset = rocketAimOffset.getValue();
        if (offset <= 0.0) {
            return center;
        }
        Vec3 eye = mc.player.getEyePosition();
        double dx = center.x - eye.x;
        double dz = center.z - eye.z;
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        if (horizontal < 1.0E-4) {
            return center;
        }
        // Perpendicular direction to the approach vector — aim beside the target
        double perpX = -dz / horizontal;
        double perpZ = dx / horizontal;
        return center.add(perpX * offset, 0.0, perpZ * offset);
    }

    /**
     * Lightweight pathfind: probe along the current dive rotation; if a solid block
     * is in the way, pitch up to fly over it or yaw sideways to slip around it.
     */
    private float[] steerAroundBlocks(float[] rotation) {
        if (mc.player == null || mc.level == null) {
            return rotation;
        }
        Vec3 eye = mc.player.getEyePosition();
        double probe = Math.min(6.0, Math.max(2.0, mc.player.getDeltaMovement().length() * 4.0));

        if (!pathBlocked(eye, rotation[0], rotation[1], probe)) {
            return rotation;
        }

        // Try pitching up progressively until the way is clear
        for (float up = 15.0F; up <= 60.0F; up += 15.0F) {
            float pitch = Mth.clamp(rotation[1] - up, -90.0F, 90.0F);
            if (!pathBlocked(eye, rotation[0], pitch, probe)) {
                return new float[]{rotation[0], pitch};
            }
        }

        // Try yawing left/right around the obstacle
        for (float side = 20.0F; side <= 60.0F; side += 20.0F) {
            if (!pathBlocked(eye, rotation[0] + side, rotation[1], probe)) {
                return new float[]{rotation[0] + side, rotation[1]};
            }
            if (!pathBlocked(eye, rotation[0] - side, rotation[1], probe)) {
                return new float[]{rotation[0] - side, rotation[1]};
            }
        }

        return rotation;
    }

    private boolean pathBlocked(Vec3 from, float yaw, float pitch, double distance) {
        float yawRad = (float) Math.toRadians(-yaw) - (float) Math.PI;
        float pitchRad = (float) Math.toRadians(-pitch);
        double dx = Math.cos(yawRad) * Math.cos(pitchRad);
        double dy = Math.sin(pitchRad);
        double dz = Math.sin(yawRad) * Math.cos(pitchRad);
        for (double d = 0.5; d <= distance; d += 0.5) {
            BlockPos pos = BlockPos.containing(from.x + dx * d, from.y + dy * d, from.z + dz * d);
            if (!mc.level.getBlockState(pos).getCollisionShape(mc.level, pos).isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private float yawDistance(float targetYaw, float currentYaw) {
        double radians = Math.toRadians(targetYaw - currentYaw);
        return Mth.clamp((float) Math.toDegrees(Math.atan2(Math.sin(radians), Math.cos(radians))), -180.0F, 180.0F);
    }

    private double distanceTo(Entity entity) {
        Vec3 eye = mc.player.getEyePosition();
        AABB box = entity.getBoundingBox();
        double x = Mth.clamp(eye.x, box.minX, box.maxX);
        double y = Mth.clamp(eye.y, box.minY, box.maxY);
        double z = Mth.clamp(eye.z, box.minZ, box.maxZ);
        return eye.distanceTo(new Vec3(x, y, z));
    }

    private void tickDiveFallStart() {
        if (mc.player.onGround()) {
            diveFallStartY = Double.NaN;
            return;
        }
        double currentY = mc.player.getY();
        if (Double.isNaN(diveFallStartY) || currentY > diveFallStartY) {
            diveFallStartY = currentY;
        }
    }

    private double diveFallDistance() {
        return Double.isNaN(diveFallStartY) ? 0.0 : Math.max(0.0, diveFallStartY - mc.player.getY());
    }

    private int findChestArmorSlot() {
        for (int slot = 0; slot < 9; slot++) {
            if (isChestArmor(mc.player.getInventory().getItem(slot))) {
                return slot;
            }
        }
        return -1;
    }

    private int findDiveElytraSlot() {
        for (int slot = 0; slot < 9; slot++) {
            if (mc.player.getInventory().getItem(slot).is(Items.ELYTRA)) {
                return slot;
            }
        }
        return -1;
    }

    private int findDiveMaceSlot() {
        int fallback = -1;
        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = mc.player.getInventory().getItem(slot);
            if (!stack.is(Items.MACE)) {
                continue;
            }
            if (fallback == -1) {
                fallback = slot;
            }
            var enchants = stack.getEnchantments();
            if (enchants != null) {
                String str = enchants.toString().toLowerCase();
                if (str.contains("density")) {
                    return slot;
                }
                for (var entry : enchants.entrySet()) {
                    String keyName = entry.getKey().getRegisteredName().toLowerCase();
                    if (keyName.contains("density")) {
                        return slot;
                    }
                }
            }
        }
        return fallback;
    }

    private boolean isChestArmor(ItemStack stack) {
        Equippable equippable = stack.get(DataComponents.EQUIPPABLE);
        return equippable != null && equippable.slot() == EquipmentSlot.CHEST;
    }

    private boolean selectDiveSlot(int slot) {
        if (slot < 0 || slot >= 9) {
            return false;
        }
        PacketUtils.setSelectedSlot(slot);
        return true;
    }

    private void resetDive(boolean restoreSlot) {
        if (restoreSlot && diveOriginalSlot >= 0 && diveOriginalSlot < 9) {
            PacketUtils.setSelectedSlot(diveOriginalSlot);
        }
        if (diveForcingGlideJump) {
            mc.options.keyJump.setDown(false);
        }
        diveState = DIVE_IDLE;
        diveOriginalSlot = -1;
        diveChestSlot = -1;
        diveElytraSlot = -1;
        diveTarget = null;
        diveNextActionTime = 0L;
        diveLastAimTime = 0L;
        diveLastAttackTime = 0L;
        diveGlideStartDeadline = 0L;
        diveGlideJumpTicks = 0;
        diveForcingGlideJump = false;
        diveFallStartY = Double.NaN;
        rocketJuiceUntil = 0L;
        recoverStartMs = 0L;
    }
}
