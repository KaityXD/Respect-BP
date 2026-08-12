package kat.respect.b2.module.modules.combat;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.MotionEvent;
import kat.respect.b2.friend.FriendManager;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.ModuleManager;
import kat.respect.b2.module.modules.misc.Teams;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.EnumSetting;
import kat.respect.b2.module.setting.KeySetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.util.AdaptiveRotationEngine;
import kat.respect.b2.util.RotationHandler;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.Random;

/**
 * World-class aim assist: silent or actual, five smoothing modes, full
 * humanization for recording (reaction delay, overshoot + correction, jitter,
 * pauses, deadzone, speed randomization, target memory) and enough raw speed
 * to double as a blatant aim.
 *
 * <p>Rotation pipeline: compute a target point (with prediction) -> smooth
 * toward it per the selected mode -> push through {@link RotationHandler} for
 * silent (packets only) or write to the player for actual view movement.</p>
 */
public final class AimAssist extends Module {

    // ---- enums ------------------------------------------------------------

    public enum Priority { DISTANCE, FOV, LOWEST_HP, HIGHEST_HP }

    public enum Activation { ALWAYS, HOLD_KEY, MOUSE_DOWN }

    public enum AimMode { SMOOTH_DAMP, LINEAR, EASE, ADAPTIVE, INSTANT }

    public enum ApplyTo { SILENT, ACTUAL }

    public enum Vertical { FULL, HALF, OFF }

    public enum AimPoint { CLOSEST, CENTER, HEAD, RANDOM, NEAREST_VECTOR }

    // ---- targeting ---------------------------------------------------------

    private final NumberSetting range = new NumberSetting("Range", "Maximum distance to acquire a target.", 4.5, 1.0, 8.0, 0.1);
    private final NumberSetting fov = new NumberSetting("FOV", "Activation cone around your crosshair in degrees. 0 = disabled (360).", 60.0, 0.0, 180.0, 1.0);
    private final EnumSetting<Priority> priority = new EnumSetting<>("Priority", "Which target wins when several are in range.", Priority.DISTANCE);
    private final BooleanSetting players = new BooleanSetting("Players", true);
    private final BooleanSetting mobs = new BooleanSetting("Mobs", false);
    private final BooleanSetting invisible = new BooleanSetting("Target Invisible", "Allow invisible players as targets.", false);
    private final BooleanSetting throughWalls = new BooleanSetting("Through Walls", "Keep targets behind blocks.", false);
    private final BooleanSetting ignoreFriends = new BooleanSetting("Ignore Friends", true);
    private final BooleanSetting ignoreTeams = new BooleanSetting("Ignore Teammates", true);
    private final NumberSetting switchDelay = new NumberSetting("Switch Delay", "Minimum ms to stay on one target before switching.", 500.0, 0.0, 2000.0, 25.0);
    private final BooleanSetting prediction = new BooleanSetting("Prediction", "Aim ahead of moving targets (horizontal full, vertical half).", false);
    private final NumberSetting predictionMs = new NumberSetting("Prediction Time", "How far ahead to aim, in ms.", 150.0, 0.0, 1000.0, 25.0);

    // ---- activation ---------------------------------------------------------

    private final EnumSetting<Activation> activation = new EnumSetting<>("Activation", "When the assist is allowed to pull.", Activation.ALWAYS);
    private final KeySetting holdKey = new KeySetting("Hold Key", "Key held to enable the assist (with Activation: Hold Key).", -1);
    private final BooleanSetting requireMouseDown = new BooleanSetting("Require Mouse Down", "Only assist while the attack button is held.", false);
    private final BooleanSetting movingToward = new BooleanSetting("Only While Moving Toward", "Assist only when your movement input points within 90 degrees of the target.", false);
    private final BooleanSetting ignoreUsing = new BooleanSetting("Ignore While Using", "Pause assist while eating, drinking or blocking.", true);

    // ---- aim ------------------------------------------------------------------

    private final EnumSetting<AimMode> aimMode = new EnumSetting<>("Aim Mode", "Smooth Damp = Unity dampening. Linear = constant angular velocity. Ease = exponential approach. Adaptive = Vape-style virtual mouse. Instant = snap.", AimMode.SMOOTH_DAMP);
    private final EnumSetting<ApplyTo> applyTo = new EnumSetting<>("Apply To", "Silent = packets only (camera free, best for recording). Actual = moves your real view.", ApplyTo.SILENT);
    private final NumberSetting speed = new NumberSetting("Speed", "Base aim speed; higher = faster pull, 20+ is blatant territory.", 6.0, 0.5, 20.0, 0.1);
    private final NumberSetting speedRandom = new NumberSetting("Speed Random", "Percent random variation on speed, rerolled every ~0.3s.", 20.0, 0.0, 100.0, 5.0);
    private final NumberSetting yawSpeed = new NumberSetting("Yaw Speed", "Multiplier for horizontal pull.", 1.0, 0.1, 2.0, 0.05);
    private final NumberSetting pitchSpeed = new NumberSetting("Pitch Speed", "Multiplier for vertical pull.", 0.75, 0.1, 2.0, 0.05);
    private final EnumSetting<Vertical> verticalMode = new EnumSetting<>("Vertical Aim", "How much the assist touches pitch.", Vertical.HALF);
    private final NumberSetting deadzone = new NumberSetting("Deadzone", "Stop pulling once within this many degrees of the target.", 1.5, 0.0, 15.0, 0.5);
    private final EnumSetting<AimPoint> aimPoint = new EnumSetting<>("Aim Point", "Where inside the hitbox to aim.", AimPoint.NEAREST_VECTOR);

    // ---- humanization ----------------------------------------------------------

    private final NumberSetting reactionDelay = new NumberSetting("Reaction Delay", "Human-like pause after acquiring before pulling, in ms.", 120.0, 0.0, 1000.0, 10.0);
    private final NumberSetting overshootChance = new NumberSetting("Overshoot Chance", "Percent chance to sweep past the target on acquire, then correct back.", 15.0, 0.0, 100.0, 5.0);
    private final NumberSetting overshootAmount = new NumberSetting("Overshoot Amount", "How many degrees past the target the sweep goes.", 8.0, 0.0, 60.0, 1.0);
    private final NumberSetting correctionSpeed = new NumberSetting("Correction Speed", "Aim speed multiplier while correcting back from an overshoot.", 1.5, 0.5, 3.0, 0.1);
    private final NumberSetting jitter = new NumberSetting("Jitter", "Tiny dual-sine wobble added to the aim in degrees (0 = off).", 0.15, 0.0, 1.0, 0.05);
    private final NumberSetting pauseChance = new NumberSetting("Pause Chance", "Percent chance per tick to hold the aim perfectly still.", 3.0, 0.0, 50.0, 1.0);
    private final NumberSetting targetMemory = new NumberSetting("Target Memory", "Keep aiming at a target's last position for this long after it leaves range or LOS.", 200.0, 0.0, 2000.0, 25.0);

    // ---- state -------------------------------------------------------------------

    private final Random random = new Random();
    private final AdaptiveRotationEngine adaptive = new AdaptiveRotationEngine();

    private LivingEntity target;
    private long targetAcquiredAt;
    private Vec3 memoryPos;
    private long memorySince;

    private long reactionEndTime;
    private long speedReRandAt;
    private float speedMul = 1f;

    private boolean overshooting;
    private float overshootYaw;
    private float overshootPitch;
    private long correctingUntil;

    private float jitterPhase;
    private float outYaw;
    private float outPitch;
    private float yawVel;
    private float pitchVel;
    private boolean initialized;
    private boolean wasPulling;

    private Vec3 randomAimPoint;
    private long aimPointReRandAt;

    public AimAssist() {
        super("AimAssist", "Silent, humanized aim assist - legit for recording, fast for blatant.", Category.COMBAT);
        addSettings(
                // Targeting
                range, fov, priority, players, mobs, invisible, throughWalls,
                ignoreFriends, ignoreTeams, switchDelay, prediction, predictionMs,
                // Activation
                activation, holdKey, requireMouseDown, movingToward, ignoreUsing,
                // Aim
                aimMode, applyTo, speed, speedRandom, yawSpeed, pitchSpeed,
                verticalMode, deadzone, aimPoint,
                // Humanization
                reactionDelay, overshootChance, overshootAmount, correctionSpeed,
                jitter, pauseChance, targetMemory
        );
    }

    @Override
    protected void onEnable() {
        resetState();
        adaptive.reset();
    }

    @Override
    protected void onDisable() {
        RotationHandler.clearSilent();
        resetState();
        adaptive.reset();
    }

    private void resetState() {
        target = null;
        memoryPos = null;
        overshooting = false;
        initialized = false;
        wasPulling = false;
        jitterPhase = 0;
        yawVel = 0;
        pitchVel = 0;
    }

    // ========================================================================
    //  Main tick
    // ========================================================================

    @EventHandler
    public void onMotion(MotionEvent event) {
        if (event.getState() != MotionEvent.State.PRE) return;
        if (!isEnabled()) return;

        LocalPlayer player = mc.player;
        Level level = mc.level;
        if (player == null || level == null || mc.screen != null) {
            clearSession();
            return;
        }

        if (ignoreUsing.getValue() && player.isUsingItem()) {
            clearSession();
            return;
        }

        if (!isActivated(player)) {
            clearSession();
            return;
        }

        long now = System.currentTimeMillis();

        // Current target became invalid -> remember its last position briefly.
        if (target != null && !isValidTarget(target)) {
            memoryPos = target.getBoundingBox().getCenter();
            memorySince = now;
            target = null;
            overshooting = false;
        }

        LivingEntity newTarget = findTarget(player, level);
        if (newTarget != null && target != null && newTarget != target
                && now - targetAcquiredAt < switchDelay.getValue()) {
            newTarget = target; // switch delay: stay on the current one
        }
        if (newTarget != target) {
            acquire(newTarget, now);
        }

        // Aim point: live target, or remembered position while it's fresh.
        Vec3 aimPoint;
        if (target != null) {
            aimPoint = computeAimPoint(target, now);
            if (prediction.getValue()) {
                Vec3 vel = target.getDeltaMovement();
                double t = predictionMs.getValue() / 1000.0;
                aimPoint = aimPoint.add(vel.x * t, vel.y * t * 0.5, vel.z * t);
            }
        } else if (memoryPos != null && now - memorySince < targetMemory.getValue()) {
            aimPoint = memoryPos;
        } else {
            clearSession();
            return;
        }

        Vec3 eyes = player.getEyePosition();
        float[] desired = AdaptiveRotationEngine.getRotations(eyes.x, eyes.y, eyes.z,
                aimPoint.x, aimPoint.y, aimPoint.z);
        float desiredYaw = desired[0];
        float desiredPitch = desired[1];

        boolean silent = applyTo.getValue() == ApplyTo.SILENT;
        float curYaw = silent && RotationHandler.isSilentActive() ? RotationHandler.getSilentYaw() : player.getYRot();
        float curPitch = silent && RotationHandler.isSilentActive() ? RotationHandler.getSilentPitch() : player.getXRot();

        // Seed smoothing continuity when coming from an idle session.
        if (aimMode.getValue() == AimMode.ADAPTIVE) {
            if (!initialized || !wasPulling) {
                outYaw = adaptive.getCurrentYaw();
                outPitch = adaptive.getCurrentPitch();
                initialized = true;
            }
        } else if (!initialized || !wasPulling) {
            outYaw = curYaw;
            outPitch = curPitch;
            yawVel = 0;
            pitchVel = 0;
            initialized = true;
        }

        // Reaction delay: hold after acquiring a new target.
        if (now < reactionEndTime) {
            hold(silent, player);
            wasPulling = true;
            return;
        }

        // Deadzone: close enough, stop pulling (classic aim-assist behavior).
        float yawErr = Mth.wrapDegrees(desiredYaw - curYaw);
        float pitchErr = desiredPitch - curPitch;
        if (Math.abs(yawErr) < deadzone.getValue() && Math.abs(pitchErr) < deadzone.getValue()) {
            hold(silent, player);
            wasPulling = true;
            return;
        }

        // Overshoot: occasionally sweep past the target and correct back.
        float[] effective = applyOvershoot(desiredYaw, desiredPitch, yawErr);
        desiredYaw = effective[0];
        desiredPitch = effective[1];

        // Randomized speed segment.
        if (now > speedReRandAt) {
            speedReRandAt = now + 200 + (int) (random.nextFloat() * 400);
            speedMul = 1f + (random.nextFloat() * 2f - 1f) * speedRandom.getValue().floatValue() / 100f;
        }
        float effSpeed = speed.getValue().floatValue() * speedMul;
        if (now < correctingUntil) {
            effSpeed *= correctionSpeed.getValue().floatValue();
        }

        // Pause chance: skip this tick entirely, holding the last aim position.
        if (random.nextInt(100) < pauseChance.getValue()) {
            hold(silent, player);
            wasPulling = true;
            return;
        }

        pull(aimPoint, desiredYaw, desiredPitch, effSpeed, player);
        apply(outYaw, outPitch, silent, player);
        wasPulling = true;
    }

    // ========================================================================
    //  Aim pipeline
    // ========================================================================

    private void pull(Vec3 aimPoint, float desiredYaw, float desiredPitch, float effSpeed, LocalPlayer player) {
        switch (aimMode.getValue()) {
            case INSTANT -> {
                outYaw = desiredYaw;
                outPitch = desiredPitch;
            }
            case LINEAR -> {
                float step = Math.max(0.05f, effSpeed * 0.9f);
                float yawStep = Mth.clamp(Mth.wrapDegrees(desiredYaw - outYaw), -step, step);
                float pitchStep = Mth.clamp(desiredPitch - outPitch, -step, step);
                outYaw += yawStep;
                outPitch += pitchStep;
            }
            case EASE -> {
                float factor = Math.min(1f, effSpeed * 0.025f);
                outYaw += Mth.wrapDegrees(desiredYaw - outYaw) * factor;
                outPitch += (desiredPitch - outPitch) * factor;
            }
            case ADAPTIVE -> {
                adaptive.setSpeed(Mth.clamp(effSpeed / 20f * 9.5f, 0.5f, 9.5f))
                        .setTolerance(Math.max(0.5f, deadzone.getValue().floatValue()))
                        .setClampStepToRemaining(true)
                        .setScaleAxesProportionally(true)
                        .setAccelerationMode(AdaptiveRotationEngine.AccelerationMode.CUBIC)
                        .setJitterEnabled(false);
                adaptive.setWorldTarget(aimPoint.x, aimPoint.y, aimPoint.z);
                adaptive.update(Math.max(10, Math.round(effSpeed * 6f)));
                outYaw = adaptive.getCurrentYaw();
                outPitch = adaptive.getCurrentPitch();
            }
            case SMOOTH_DAMP -> {
                float smoothTime = Mth.clamp(0.55f / effSpeed, 0.015f, 1.0f);
                float[] dampYaw = smoothDampAngle(outYaw, desiredYaw, yawVel, smoothTime, 360f, 0.05f);
                outYaw = dampYaw[0];
                yawVel = dampYaw[1];
                float[] dampPitch = smoothDamp(outPitch, desiredPitch, pitchVel, smoothTime, 360f, 0.05f);
                outPitch = dampPitch[0];
                pitchVel = dampPitch[1];
            }
        }

        // Axis multipliers (skipped for instant — it's already at the target).
        if (aimMode.getValue() != AimMode.INSTANT) {
            float prevYaw = outYaw;
            float prevPitch = outPitch;
            float yawStep = Mth.wrapDegrees(outYaw - prevYaw);
            float pitchStep = outPitch - prevPitch;

            yawStep *= yawSpeed.getValue().floatValue();
            switch (verticalMode.getValue()) {
                case FULL -> pitchStep *= pitchSpeed.getValue().floatValue();
                case HALF -> pitchStep *= 0.5f * pitchSpeed.getValue().floatValue();
                case OFF -> pitchStep = 0f; // vertical untouched
            }

            outYaw = prevYaw + yawStep;
            outPitch = prevPitch + pitchStep;
        }

        // Vertical off keeps pitch pinned to the player's real view.
        if (verticalMode.getValue() == Vertical.OFF) {
            outPitch = mc.player != null ? mc.player.getXRot() : outPitch;
        }

        // Jitter: dual-sine human wobble.
        float j = jitter.getValue().floatValue();
        if (j > 0.001f) {
            jitterPhase += 0.25f + random.nextFloat() * 0.25f;
            float jYaw = (float) (Math.sin(jitterPhase) * j + Math.sin(jitterPhase * 2.7 + 1.3) * j * 0.4);
            float jPitch = (float) (Math.sin(jitterPhase * 1.7 + 0.6) * j + Math.sin(jitterPhase * 3.1 + 2.2) * j * 0.35);
            outYaw += verticalMode.getValue() == Vertical.OFF ? jYaw : jYaw;
            outPitch += verticalMode.getValue() == Vertical.OFF ? 0f : jPitch;
        }

        outPitch = Mth.clamp(outPitch, -90f, 90f);
    }

    /** Holds the current aim position (silent: keeps the packet rotation alive). */
    private void hold(boolean silent, LocalPlayer player) {
        if (silent) {
            float pitch = verticalMode.getValue() == Vertical.OFF ? player.getXRot() : outPitch;
            RotationHandler.setSilent(outYaw, pitch, 10f, RotationHandler.PRIORITY_HIGH);
        }
    }

    private void apply(float yaw, float pitch, boolean silent, LocalPlayer player) {
        if (silent) {
            RotationHandler.setSilent(yaw, pitch, 10f, RotationHandler.PRIORITY_HIGH);
        } else {
            player.setYRot(yaw);
            player.setXRot(pitch);
            player.yHeadRot = yaw;
            player.yBodyRot = yaw;
        }
    }

    /**
     * Overshoot state machine. While sweeping, returns the overshoot point;
     * otherwise returns the real desired rotation. When the sweep point is
     * reached the correction phase begins (boosted speed via correctingUntil).
     */
    private float[] applyOvershoot(float desiredYaw, float desiredPitch, float yawErr) {
        if (overshooting) {
            if (Math.abs(Mth.wrapDegrees(overshootYaw - outYaw)) < 2f
                    && Math.abs(overshootPitch - outPitch) < 2f) {
                overshooting = false;
                correctingUntil = System.currentTimeMillis() + 250;
            }
        } else if (aimMode.getValue() != AimMode.INSTANT
                && random.nextInt(100) < overshootChance.getValue()) {
            float amt = overshootAmount.getValue().floatValue() * (0.6f + random.nextFloat() * 0.8f);
            overshooting = true;
            overshootYaw = desiredYaw + (yawErr >= 0 ? 1 : -1) * amt;
            overshootPitch = desiredPitch + (random.nextFloat() * 2f - 1f) * amt * 0.3f;
        }
        if (overshooting) {
            return new float[]{overshootYaw, overshootPitch};
        }
        return new float[]{desiredYaw, desiredPitch};
    }

    private void acquire(LivingEntity newTarget, long now) {
        target = newTarget;
        memoryPos = null;
        overshooting = false;
        if (newTarget == null) return;
        targetAcquiredAt = now;
        reactionEndTime = now + reactionDelay.getValue().longValue();
        aimPointReRandAt = now + 400 + (int) (random.nextFloat() * 400);
    }

    private void clearSession() {
        if (target == null && memoryPos == null) return;
        target = null;
        memoryPos = null;
        overshooting = false;
        wasPulling = false;
        if (applyTo.getValue() == ApplyTo.SILENT) {
            RotationHandler.clearSilent();
        }
        if (aimMode.getValue() == AimMode.ADAPTIVE) {
            adaptive.clearTarget();
        }
    }

    // ========================================================================
    //  Targeting
    // ========================================================================

    private boolean isActivated(LocalPlayer player) {
        switch (activation.getValue()) {
            case HOLD_KEY -> {
                if (!holdKey.isPressed()) return false;
            }
            case MOUSE_DOWN -> {
                if (!mc.options.keyAttack.isDown()) return false;
            }
        }
        if (requireMouseDown.getValue() && !mc.options.keyAttack.isDown()) return false;
        if (movingToward.getValue() && target != null && hasMovementInput(player)) {
            float[] rots = AdaptiveRotationEngine.getRotations(
                    player.getEyePosition().x, player.getEyePosition().y, player.getEyePosition().z,
                    target.getX(), target.getY() + target.getBbHeight() * 0.5, target.getZ());
            float moveAngleDeg = getMovementDirectionDeg(player);
            float diff = Math.abs(Mth.wrapDegrees(rots[0] - (player.getYRot() + moveAngleDeg)));
            if (diff > 90f) return false;
        }
        return true;
    }

    private float getMovementDirectionDeg(LocalPlayer player) {
        float forward = (player.input.keyPresses.forward() ? 1f : 0f) - (player.input.keyPresses.backward() ? 1f : 0f);
        float strafe = (player.input.keyPresses.left() ? 1f : 0f) - (player.input.keyPresses.right() ? 1f : 0f);
        if (forward == 0f && strafe == 0f) return 0f;
        return (float) Math.toDegrees(Math.atan2(-strafe, forward));
    }

    private boolean hasMovementInput(LocalPlayer player) {
        return player.input.keyPresses.forward() || player.input.keyPresses.backward()
                || player.input.keyPresses.left() || player.input.keyPresses.right();
    }

    private LivingEntity findTarget(LocalPlayer player, Level level) {
        double rangeD = range.getValue();
        double fovD = fov.getValue();
        Vec3 eyes = player.getEyePosition();
        Vec3 look = player.getLookAngle();

        LivingEntity best = null;
        double bestScore = Double.MAX_VALUE;

        for (Entity entity : level.getEntities(null, player.getBoundingBox().inflate(rangeD))) {
            if (!(entity instanceof LivingEntity living) || !isValidTarget(living)) continue;

            // FOV cone: angle between look vector and direction to the entity center.
            Vec3 dir = living.getBoundingBox().getCenter().subtract(eyes).normalize();
            double angle = Math.toDegrees(Math.acos(Mth.clamp(look.dot(dir), -1.0, 1.0)));
            if (fovD > 0 && angle > fovD) continue;

            double score;
            switch (priority.getValue()) {
                case FOV -> score = angle;
                case LOWEST_HP -> score = living.getHealth();
                case HIGHEST_HP -> score = -living.getHealth();
                default -> score = player.distanceTo(living);
            }
            if (score < bestScore) {
                bestScore = score;
                best = living;
            }
        }
        return best;
    }

    private boolean isValidTarget(LivingEntity entity) {
        if (entity == null || !entity.isAlive() || entity.getHealth() <= 0) return false;
        if (entity == mc.player || entity == mc.getCameraEntity()) return false;
        if (AntiBot.isBot(entity)) return false;

        if (entity instanceof Player p) {
            if (!players.getValue()) return false;
            if (p.isCreative() || p.isSpectator()) return false;
            if (ignoreFriends.getValue() && FriendManager.INSTANCE.isFriend(p.getGameProfile().name())) return false;
            if (ignoreTeams.getValue()) {
                Teams teams = ModuleManager.INSTANCE.getModule(Teams.class);
                if (teams != null && teams.isTeammate(p)) return false;
            }
        } else if (!mobs.getValue()) {
            return false;
        }

        if (!invisible.getValue() && entity.isInvisible()) return false;
        if (!throughWalls.getValue() && !mc.player.hasLineOfSight(entity)) return false;

        return mc.player.distanceTo(entity) <= range.getValue();
    }

    // ========================================================================
    //  Aim points
    // ========================================================================

    private Vec3 computeAimPoint(LivingEntity entity, long now) {
        AABB bb = entity.getBoundingBox();
        switch (aimPoint.getValue()) {
            case CENTER -> {
                return bb.getCenter();
            }
            case HEAD -> {
                return new Vec3(bb.getCenter().x, bb.minY + entity.getBbHeight() * 0.9, bb.getCenter().z);
            }
            case RANDOM -> {
                if (randomAimPoint == null || now > aimPointReRandAt) {
                    randomAimPoint = new Vec3(
                            bb.minX + random.nextFloat() * (bb.maxX - bb.minX),
                            bb.minY + random.nextFloat() * (bb.maxY - bb.minY),
                            bb.minZ + random.nextFloat() * (bb.maxZ - bb.minZ));
                    aimPointReRandAt = now + 400 + (int) (random.nextFloat() * 400);
                }
                return randomAimPoint;
            }
            case NEAREST_VECTOR -> {
                Vec3 eyes = mc.player.getEyePosition();
                float currentYaw = mc.player.getYRot();
                float currentPitch = mc.player.getXRot();

                float f = Mth.cos(-currentYaw * 0.017453292F - (float) Math.PI);
                float f1 = Mth.sin(-currentYaw * 0.017453292F - (float) Math.PI);
                float f2 = -Mth.cos(-currentPitch * 0.017453292F);
                float f3 = Mth.sin(-currentPitch * 0.017453292F);
                Vec3 lookVec = new Vec3(f1 * f2, f3, f * f2);

                double maxT = range.getValue();
                double step = maxT / 15.0;
                double bestDistSq = Double.MAX_VALUE;
                Vec3 bestPoint = null;

                for (int i = 0; i <= 15; i++) {
                    double t = i * step;
                    Vec3 rayPoint = eyes.add(lookVec.scale(t));
                    Vec3 boxPoint = new Vec3(
                            Mth.clamp(rayPoint.x, bb.minX, bb.maxX),
                            Mth.clamp(rayPoint.y, bb.minY, bb.maxY),
                            Mth.clamp(rayPoint.z, bb.minZ, bb.maxZ));
                    double dSq = rayPoint.distanceToSqr(boxPoint);
                    if (dSq < bestDistSq) {
                        bestDistSq = dSq;
                        bestPoint = boxPoint;
                    }
                }
                return bestPoint != null ? bestPoint : bb.getCenter();
            }
            default -> { // CLOSEST: clamp the eye position into the box
                Vec3 eyes = mc.player.getEyePosition();
                return new Vec3(
                        Mth.clamp(eyes.x, bb.minX, bb.maxX),
                        Mth.clamp(eyes.y, bb.minY, bb.maxY),
                        Mth.clamp(eyes.z, bb.minZ, bb.maxZ));
            }
        }
    }

    public LivingEntity getTarget() {
        return target;
    }

    // ========================================================================
    //  Smoothing math (Unity smooth damp)
    // ========================================================================

    private float[] smoothDampAngle(float current, float target, float currentVelocity,
                                    float smoothTime, float maxSpeed, float deltaTime) {
        float diff = Mth.wrapDegrees(target - current);
        return smoothDamp(current, current + diff, currentVelocity, smoothTime, maxSpeed, deltaTime);
    }

    private float[] smoothDamp(float current, float target, float currentVelocity,
                               float smoothTime, float maxSpeed, float deltaTime) {
        smoothTime = Math.max(0.0001f, smoothTime);
        float num = 2.0f / smoothTime;
        float num2 = num * deltaTime;
        float num3 = 1.0f / (1.0f + num2 + 0.48f * num2 * num2 + 0.235f * num2 * num2 * num2);
        float num4 = current - target;
        float num5 = target;
        float num6 = maxSpeed * smoothTime;
        num4 = Mth.clamp(num4, -num6, num6);
        float target2 = current - num4;
        float num7 = (currentVelocity + num * num4) * deltaTime;
        currentVelocity = (currentVelocity - num * num7) * num3;
        float num8 = target2 + (num4 + num7) * num3;
        if (num5 - current > 0.0f == num8 > num5) {
            num8 = num5;
            currentVelocity = (num8 - num5) / deltaTime;
        }
        return new float[]{num8, currentVelocity};
    }
}
