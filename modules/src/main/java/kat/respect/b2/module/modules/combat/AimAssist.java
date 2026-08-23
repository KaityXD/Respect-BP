package kat.respect.b2.module.modules.combat;

import kat.respect.b2.event.EventHandler;
import kat.respect.b2.event.events.Render3DEvent;
import kat.respect.b2.friend.FriendManager;
import kat.respect.b2.module.Category;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.ModuleManager;
import kat.respect.b2.module.modules.misc.Teams;
import kat.respect.b2.module.setting.BooleanSetting;
import kat.respect.b2.module.setting.EnumSetting;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.util.TargetSync;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

/**
 * AimAssist — port of Starware's AimAssist (Kaity + Sticky modes).
 *
 * Kaity: proportional pull whose speed scales with FOV position, anti-pull
 * damping that yields while the mouse pulls away, and a requirement that the
 * player is physically moving the mouse (assist, not lock).
 *
 * Sticky: magnetic attraction with FOV falloff, distance scaling, centered
 * lock-on bonus, and a mouse-speed threshold that breaks the lock when the
 * player fights it.
 *
 * Both quantize every step to the Minecraft mouse GCD, and the per-frame step
 * is clamped so a target switch can never yank the view.
 */
public final class AimAssist extends Module {

    public enum PriorityMode { DISTANCE, ANGLE }

    public enum FovCurve { LINEAR, SMOOTHSTEP, EXPONENTIAL }

    public enum AntiPullMode { OFF, SMOOTH, STRICT }

    public enum Mode { KAITY, STICKY }

    public enum AimPoint { NEAREST_VECTOR, HEAD, CENTER, CLOSEST, FEET }

    // Shared / General Settings
    private final EnumSetting<Mode> mode = new EnumSetting<>("Mode", "Aim assist algorithm mode", Mode.KAITY);
    private final EnumSetting<PriorityMode> priority = new EnumSetting<>("Priority", "Target selection priority", PriorityMode.DISTANCE);
    private final NumberSetting range = new NumberSetting("Range", "Maximum targeting reach in blocks", 4.5, 1.0, 6.0, 0.1);
    private final NumberSetting fov = new NumberSetting("FOV", "Targeting field of view limit in degrees", 90.0, 5.0, 360.0, 5.0);
    private final BooleanSetting clickOnly = new BooleanSetting("Click Only", "Only assist while holding attack button", false);
    private final BooleanSetting weaponOnly = new BooleanSetting("Weapon Only", "Only assist when holding a sword or axe", false);
    private final BooleanSetting blockCheck = new BooleanSetting("Block Check", "Pause assistance when breaking blocks", true);
    private final BooleanSetting targetsMobs = new BooleanSetting("Mobs", "Target mobs in addition to players", false);
    private final BooleanSetting sameTarget = new BooleanSetting("Same Target", "Aim the shared target locked by other combat modules", false);
    private final EnumSetting<AimPoint> aimPoint = new EnumSetting<>("Aim Point", "Where on the target's hitbox to aim: nearest vector to the crosshair, head, center, closest point, or feet", AimPoint.NEAREST_VECTOR);

    // Kaity Mode Settings
    private final NumberSetting horizontalSpeed = new NumberSetting("Horizontal Speed", "Horizontal aim assist movement speed", 3.0, 0.1, 15.0, 0.1);
    private final NumberSetting verticalSpeed = new NumberSetting("Vertical Speed", "Vertical aim assist movement speed", 2.0, 0.0, 15.0, 0.1);
    private final EnumSetting<FovCurve> fovCurve = new EnumSetting<>("FOV Scaling", "Speed attenuation curve near FOV boundary", FovCurve.SMOOTHSTEP);
    private final EnumSetting<AntiPullMode> antiPullMode = new EnumSetting<>("Anti-Pull Mode", "Handling manual mouse input opposing aim target", AntiPullMode.SMOOTH);
    private final NumberSetting antiPullFactor = new NumberSetting("Anti-Pull Damping", "Dampening multiplier when pulling away from target", 0.35, 0.0, 1.0, 0.05);
    private final BooleanSetting requireMouseMovement = new BooleanSetting("Require Movement", "Only assist when active physical mouse movement is detected", true);
    private final BooleanSetting stopOnHorz = new BooleanSetting("Stop on Horz", "Stop horizontal assist when crosshair overlaps target width", false);
    private final BooleanSetting stopOnVert = new BooleanSetting("Stop on Vert", "Stop vertical assist when crosshair overlaps target height", false);
    private final BooleanSetting aimYaw = new BooleanSetting("Aim Yaw", "Assist horizontal rotations", true);
    private final BooleanSetting aimPitch = new BooleanSetting("Aim Pitch", "Assist vertical rotations", true);
    private final BooleanSetting humanizeJitter = new BooleanSetting("Humanize Jitter", "Inject subtle GCD-aligned micro-movements to simulate sensor noise", false);
    private final NumberSetting jitterIntensity = new NumberSetting("Jitter Intensity", "Magnitude of micro-jitter noise steps", 0.5, 0.1, 2.0, 0.1);

    // Sticky Mode Settings
    private final NumberSetting stickyHorizStrength = new NumberSetting("Sticky Horiz", "Horizontal magnetic sticky attraction strength", 4.0, 0.5, 10.0, 0.1);
    private final NumberSetting stickyVertStrength = new NumberSetting("Sticky Vert", "Vertical magnetic sticky attraction strength", 2.5, 0.0, 10.0, 0.1);
    private final NumberSetting stickinessFactor = new NumberSetting("Stickiness Lock", "Intensity of lock-on tracking when crosshair is centered", 0.8, 0.1, 1.0, 0.05);
    private final NumberSetting trackingResponsiveness = new NumberSetting("Responsiveness", "Smoothing responsiveness for target position changes", 6.0, 1.0, 15.0, 0.5);
    private final NumberSetting stickyFOVFalloff = new NumberSetting("Sticky Falloff", "FOV radius where sticky magnetic force fades out", 30.0, 5.0, 180.0, 5.0);
    private final BooleanSetting distanceFactor = new BooleanSetting("Distance Scaling", "Scale stickiness based on distance to target", true);
    private final NumberSetting stickyMouseThreshold = new NumberSetting("Mouse Threshold", "Mouse movement speed threshold to break sticky lock (0 = lock always)", 0.0, 0.0, 5.0, 0.1);
    private final BooleanSetting stickyYawLock = new BooleanSetting("Sticky Yaw", "Enable horizontal sticky assistance", true);
    private final BooleanSetting stickyPitchLock = new BooleanSetting("Sticky Pitch", "Enable vertical sticky assistance", true);

    private float lastSetYaw = 0f;
    private float lastSetPitch = 0f;
    private long lastFrameTime = System.nanoTime();
    private float frameDt = 0.05f;

    public AimAssist() {
        super("AimAssist", "Smoothly aims at targets with anti-cheat safe GCD clamping", Category.COMBAT);

        // Kaity mode setting visibilities
        horizontalSpeed.setVisibility(() -> mode.getValue() == Mode.KAITY);
        verticalSpeed.setVisibility(() -> mode.getValue() == Mode.KAITY);
        fovCurve.setVisibility(() -> mode.getValue() == Mode.KAITY);
        antiPullMode.setVisibility(() -> mode.getValue() == Mode.KAITY);
        antiPullFactor.setVisibility(() -> mode.getValue() == Mode.KAITY && antiPullMode.getValue() != AntiPullMode.OFF);
        requireMouseMovement.setVisibility(() -> mode.getValue() == Mode.KAITY);
        stopOnHorz.setVisibility(() -> mode.getValue() == Mode.KAITY);
        stopOnVert.setVisibility(() -> mode.getValue() == Mode.KAITY);
        aimYaw.setVisibility(() -> mode.getValue() == Mode.KAITY);
        aimPitch.setVisibility(() -> mode.getValue() == Mode.KAITY);
        humanizeJitter.setVisibility(() -> mode.getValue() == Mode.KAITY);
        jitterIntensity.setVisibility(() -> mode.getValue() == Mode.KAITY && humanizeJitter.getValue());

        // Sticky mode setting visibilities
        stickyHorizStrength.setVisibility(() -> mode.getValue() == Mode.STICKY);
        stickyVertStrength.setVisibility(() -> mode.getValue() == Mode.STICKY);
        stickinessFactor.setVisibility(() -> mode.getValue() == Mode.STICKY);
        trackingResponsiveness.setVisibility(() -> mode.getValue() == Mode.STICKY);
        stickyFOVFalloff.setVisibility(() -> mode.getValue() == Mode.STICKY);
        distanceFactor.setVisibility(() -> mode.getValue() == Mode.STICKY);
        stickyMouseThreshold.setVisibility(() -> mode.getValue() == Mode.STICKY);
        stickyYawLock.setVisibility(() -> mode.getValue() == Mode.STICKY);
        stickyPitchLock.setVisibility(() -> mode.getValue() == Mode.STICKY);

        addSettings(
                mode, priority, range, fov, clickOnly, weaponOnly, blockCheck, targetsMobs, sameTarget, aimPoint,
                horizontalSpeed, verticalSpeed, fovCurve, antiPullMode, antiPullFactor, requireMouseMovement,
                stopOnHorz, stopOnVert, aimYaw, aimPitch, humanizeJitter, jitterIntensity,
                stickyHorizStrength, stickyVertStrength, stickinessFactor, trackingResponsiveness,
                stickyFOVFalloff, distanceFactor, stickyMouseThreshold, stickyYawLock, stickyPitchLock
        );
    }

    @Override
    protected void onEnable() {
        lastFrameTime = System.nanoTime();
        if (mc.player != null) {
            lastSetYaw = mc.player.getYRot();
            lastSetPitch = mc.player.getXRot();
        }
    }

    @EventHandler
    public void onGameRender(Render3DEvent event) {
        if (!isEnabled()) return;

        LocalPlayer player = mc.player;
        Level level = mc.level;

        if (player == null || level == null || mc.screen != null) {
            return;
        }

        if (clickOnly.getValue() && GLFW.glfwGetMouseButton(mc.getWindow().handle(), GLFW.GLFW_MOUSE_BUTTON_LEFT) != GLFW.GLFW_PRESS) {
            return;
        }

        if (blockCheck.getValue() && mc.gameMode != null && mc.gameMode.isDestroying()) {
            return;
        }

        if (weaponOnly.getValue()) {
            boolean isWeapon = player.getMainHandItem().is(ItemTags.SWORDS) || player.getMainHandItem().is(ItemTags.AXES);
            if (!isWeapon) {
                return;
            }
        }

        long now = System.nanoTime();
        frameDt = (now - lastFrameTime) / 1_000_000_000f;
        if (frameDt > 0.1f) frameDt = 0.1f;
        if (frameDt < 0.001f) frameDt = 0.001f;
        lastFrameTime = now;

        if (mode.getValue() == Mode.KAITY) {
            tickKaity(player, level);
        } else {
            tickSticky(player, level);
        }
    }

    // =====================================================================
    //  Kaity mode
    // =====================================================================

    private void tickKaity(LocalPlayer player, Level level) {
        float currentYaw = player.getYRot();
        float currentPitch = player.getXRot();

        float deltaYaw = wrapAngle(currentYaw - lastSetYaw);
        float deltaPitch = currentPitch - lastSetPitch;

        lastSetYaw = currentYaw;
        lastSetPitch = currentPitch;

        LivingEntity target = findOptimalTarget(player, level);
        if (target == null) return;

        float[] targetRotations = calculateAdvancedRotations(player, target);

        float yawDiff = wrapAngle(targetRotations[0] - currentYaw);
        float pitchDiff = targetRotations[1] - currentPitch;
        double angleDiff = Math.hypot(yawDiff, pitchDiff);

        float halfFov = fov.getValue().floatValue() / 2.0f;
        if (angleDiff > halfFov) return;

        double t = Math.min(1.0, angleDiff / halfFov);
        float fovFactor = 1.0f;
        switch (fovCurve.getValue()) {
            case LINEAR -> fovFactor = (float) (1.0 - t);
            case SMOOTHSTEP -> fovFactor = (float) (1.0 - (3.0 * t * t - 2.0 * t * t * t));
            case EXPONENTIAL -> fovFactor = (float) Math.exp(-2.5 * t);
        }

        double dist = player.distanceTo(target);
        double bbWidth = target.getBbWidth();
        double bbHeight = target.getBbHeight();

        double angularWidth = Math.toDegrees(Math.atan2(bbWidth / 2.0, dist)) * 2.0;
        double angularHeight = Math.toDegrees(Math.atan2(bbHeight / 2.0, dist)) * 2.0;

        boolean isOverHorz = Math.abs(yawDiff) < angularWidth / 2.0;
        boolean isOverVert = Math.abs(pitchDiff) < angularHeight / 2.0;

        float speedH = horizontalSpeed.getValue().floatValue() * fovFactor;
        float speedV = verticalSpeed.getValue().floatValue() * fovFactor;

        if (stopOnHorz.getValue() && isOverHorz) speedH = 0f;
        if (stopOnVert.getValue() && isOverVert) speedV = 0f;
        if (!aimYaw.getValue()) speedH = 0f;
        if (!aimPitch.getValue()) speedV = 0f;

        double inputMag = Math.hypot(deltaYaw, deltaPitch);
        boolean isMovingMouse = inputMag > 0.0001;

        if (requireMouseMovement.getValue() && !isMovingMouse) {
            return;
        }

        float antiPullDampH = 1.0f;
        float antiPullDampV = 1.0f;

        if (isMovingMouse && antiPullMode.getValue() != AntiPullMode.OFF) {
            float dampMin = antiPullFactor.getValue().floatValue();
            if (antiPullMode.getValue() == AntiPullMode.STRICT) {
                if (Math.signum(deltaYaw) != 0 && Math.signum(deltaYaw) != Math.signum(yawDiff)) {
                    antiPullDampH = dampMin;
                }
                if (Math.signum(deltaPitch) != 0 && Math.signum(deltaPitch) != Math.signum(pitchDiff)) {
                    antiPullDampV = dampMin;
                }
            } else if (antiPullMode.getValue() == AntiPullMode.SMOOTH) {
                double targetMag = Math.hypot(yawDiff, pitchDiff);
                if (targetMag > 0.001) {
                    double cosAngle = (deltaYaw * yawDiff + deltaPitch * pitchDiff) / (inputMag * targetMag);
                    if (cosAngle < 0) {
                        double normCos = 1.0 + cosAngle;
                        float damp = (float) (normCos * (1.0 - dampMin) + dampMin);
                        antiPullDampH = damp;
                        antiPullDampV = damp;
                    }
                }
            }
        }

        float desiredStepYaw = yawDiff * speedH * antiPullDampH * frameDt;
        float desiredStepPitch = pitchDiff * speedV * antiPullDampV * frameDt;

        // Rework: cap the step so a target switch can never yank the view.
        float maxStepH = speedH * 45.0f * frameDt;
        float maxStepV = speedV * 45.0f * frameDt;
        desiredStepYaw = Mth.clamp(desiredStepYaw, -maxStepH, maxStepH);
        desiredStepPitch = Mth.clamp(desiredStepPitch, -maxStepV, maxStepV);

        float[] quantized = quantizeSteps(desiredStepYaw, desiredStepPitch);
        long stepsYaw = Math.round(quantized[0]);
        long stepsPitch = Math.round(quantized[1]);

        if (humanizeJitter.getValue() && (stepsYaw != 0 || stepsPitch != 0 || !requireMouseMovement.getValue())) {
            double time = System.currentTimeMillis() * 0.003;
            float intensity = jitterIntensity.getValue().floatValue();
            double noiseX = Math.sin(time * 1.7) * Math.cos(time * 0.9) * intensity;
            double noiseY = Math.cos(time * 1.4) * Math.sin(time * 1.1) * intensity;

            stepsYaw += Math.round(noiseX);
            stepsPitch += Math.round(noiseY);
        }

        applySteps(player, stepsYaw, stepsPitch, speedH, speedV);
    }

    // =====================================================================
    //  Sticky mode
    // =====================================================================

    private void tickSticky(LocalPlayer player, Level level) {
        float currentYaw = player.getYRot();
        float currentPitch = player.getXRot();

        float deltaYaw = wrapAngle(currentYaw - lastSetYaw);
        float deltaPitch = currentPitch - lastSetPitch;

        lastSetYaw = currentYaw;
        lastSetPitch = currentPitch;

        LivingEntity target = findOptimalTarget(player, level);
        if (target == null) return;

        float[] targetRotations = calculateAdvancedRotations(player, target);

        float yawDiff = wrapAngle(targetRotations[0] - currentYaw);
        float pitchDiff = targetRotations[1] - currentPitch;
        double angleDiff = Math.hypot(yawDiff, pitchDiff);

        float falloffRadius = stickyFOVFalloff.getValue().floatValue();
        if (angleDiff > falloffRadius) return;

        double t = angleDiff / falloffRadius;
        float falloff = (float) (1.0 - (3.0 * t * t - 2.0 * t * t * t));

        double distScale = 1.0;
        if (distanceFactor.getValue()) {
            double dist = player.distanceTo(target);
            distScale = Math.max(0.4, Math.min(1.2, 3.5 / Math.max(1.0, dist)));
        }

        double lockRatio = Math.max(0.0, 1.0 - angleDiff / 8.0) * stickinessFactor.getValue();

        double inputRate = Math.hypot(deltaYaw, deltaPitch) / Math.max(0.001, frameDt);
        double mouseDamp = 1.0;
        float thresh = stickyMouseThreshold.getValue().floatValue();
        if (thresh > 0f && inputRate > thresh * 20.0) {
            double over = (inputRate - thresh * 20.0) / (thresh * 40.0);
            mouseDamp = Math.max(0.1, 1.0 - Math.min(0.9, over));
        }

        double resp = trackingResponsiveness.getValue();
        double dampFactor = 1.0 - Math.exp(-resp * frameDt);

        float speedH = (float) (stickyHorizStrength.getValue() * falloff * distScale * (1.0 + lockRatio) * mouseDamp * dampFactor);
        float speedV = (float) (stickyVertStrength.getValue() * falloff * distScale * (1.0 + lockRatio) * mouseDamp * dampFactor);

        if (!stickyYawLock.getValue()) speedH = 0f;
        if (!stickyPitchLock.getValue()) speedV = 0f;

        float desiredStepYaw = yawDiff * speedH;
        float desiredStepPitch = pitchDiff * speedV;

        // Rework: cap the step so a target switch can never yank the view.
        float maxStepH = speedH * 45.0f * frameDt;
        float maxStepV = speedV * 45.0f * frameDt;
        desiredStepYaw = Mth.clamp(desiredStepYaw, -maxStepH, maxStepH);
        desiredStepPitch = Mth.clamp(desiredStepPitch, -maxStepV, maxStepV);

        float[] quantized = quantizeSteps(desiredStepYaw, desiredStepPitch);
        long stepsYaw = Math.round(quantized[0]);
        long stepsPitch = Math.round(quantized[1]);

        applySteps(player, stepsYaw, stepsPitch, speedH, speedV);
    }

    // =====================================================================
    //  Shared helpers
    // =====================================================================

    /**
     * Convert desired angular deltas into GCD-aligned mouse steps.
     * Returns {stepsYaw, stepsPitch} already rounded.
     */
    private float[] quantizeSteps(float deltaYaw, float deltaPitch) {
        float sens = mc.options.sensitivity().get().floatValue() * 0.6F + 0.2F;
        float gcd = sens * sens * sens * 1.2F;
        return new float[]{Math.round(deltaYaw / gcd), Math.round(deltaPitch / gcd)};
    }

    private void applySteps(LocalPlayer player, long stepsYaw, long stepsPitch, float speedH, float speedV) {
        float sens = mc.options.sensitivity().get().floatValue() * 0.6F + 0.2F;
        float gcd = sens * sens * sens * 1.2F;

        float finalDeltaYaw = stepsYaw * gcd;
        float finalDeltaPitch = stepsPitch * gcd;

        if (finalDeltaYaw != 0f && speedH > 0f) {
            float nextYaw = player.getYRot() + finalDeltaYaw;
            player.setYRot(nextYaw);
            lastSetYaw = nextYaw;
        }
        if (finalDeltaPitch != 0f && speedV > 0f) {
            float nextPitch = Mth.clamp(player.getXRot() + finalDeltaPitch, -90.0F, 90.0F);
            player.setXRot(nextPitch);
            lastSetPitch = nextPitch;
        }

        player.yRotO = player.getYRot();
        player.xRotO = player.getXRot();
    }

    private boolean isValidTarget(LocalPlayer player, LivingEntity entity) {
        if (entity.isRemoved() || entity.deathTime > 5 || entity == player || entity == mc.getCameraEntity()) return false;
        if (!(entity instanceof Player) && !targetsMobs.getValue()) return false;

        if (entity instanceof Player p) {
            if (p.isCreative() || p.isSpectator()) return false;
            if (FriendManager.INSTANCE.isFriend(p.getGameProfile().name())) return false;
            Teams teams = (Teams) ModuleManager.INSTANCE.getModule(Teams.class);
            if (teams != null && teams.isTeammate(p)) return false;
        }

        double dist = player.distanceTo(entity);
        boolean canSee = player.hasLineOfSight(entity);
        double limit = range.getValue();

        if (dist > limit || !canSee) return false;

        float[] rotations = calculateAdvancedRotations(player, entity);
        float yawDiff = wrapAngle(rotations[0] - player.getYRot());
        float pitchDiff = rotations[1] - player.getXRot();
        double angleDiff = Math.hypot(yawDiff, pitchDiff);

        return angleDiff <= fov.getValue() / 2.0;
    }

    private LivingEntity findOptimalTarget(LocalPlayer player, Level level) {
        if (sameTarget.getValue()) {
            Entity synced = TargetSync.get();
            if (synced instanceof LivingEntity living && isValidTarget(player, living)) {
                TargetSync.set(living);
                return living;
            }
        }

        double maxRange = range.getValue();
        LivingEntity best = null;
        double bestVal = Double.MAX_VALUE;

        for (Entity entity : level.getEntities(null, player.getBoundingBox().inflate(maxRange))) {
            if (!(entity instanceof LivingEntity living) || !isValidTarget(player, living)) continue;
            if (AntiBot.isBot(living)) continue;

            if (priority.getValue() == PriorityMode.DISTANCE) {
                double dist = player.distanceTo(living);
                if (dist < bestVal) {
                    bestVal = dist;
                    best = living;
                }
            } else if (priority.getValue() == PriorityMode.ANGLE) {
                float[] rotations = calculateAdvancedRotations(player, living);
                float yawDiff = wrapAngle(rotations[0] - player.getYRot());
                float pitchDiff = rotations[1] - player.getXRot();
                double angleDiff = Math.hypot(yawDiff, pitchDiff);

                if (angleDiff < bestVal) {
                    bestVal = angleDiff;
                    best = living;
                }
            }
        }

        if (best != null) {
            TargetSync.set(best);
        }

        return best;
    }

    private float wrapAngle(float angle) {
        return ((((angle) % 360f) + 540f) % 360f) - 180f;
    }

    private float[] calculateAdvancedRotations(LocalPlayer player, LivingEntity entity) {
        Vec3 point = aimPointPosition(player, entity);

        double dX = point.x - player.getX();
        double dZ = point.z - player.getZ();
        double dY = point.y - (player.getY() + player.getEyeHeight());

        float yaw = (float) Math.toDegrees(Math.atan2(dZ, dX)) - 90.0F;
        float pitch = (float) -Math.toDegrees(Math.atan2(dY, Math.hypot(dX, dZ)));

        return new float[]{yaw, pitch};
    }

    /** Resolve the target point on the opponent's hitbox for the selected Aim Point mode. */
    private Vec3 aimPointPosition(LocalPlayer player, LivingEntity entity) {
        AABB bb = entity.getBoundingBox();

        switch (aimPoint.getValue()) {
            case HEAD:
                return new Vec3(entity.getX(), entity.getY() + entity.getEyeHeight(), entity.getZ());

            case CENTER:
                return new Vec3(
                        (bb.minX + bb.maxX) / 2.0,
                        entity.getY() + entity.getBbHeight() / 2.0,
                        (bb.minZ + bb.maxZ) / 2.0);

            case CLOSEST:
                return new Vec3(
                        Math.max(bb.minX, Math.min(player.getX(), bb.maxX)),
                        Math.max(bb.minY, Math.min(player.getY() + player.getEyeHeight(), bb.maxY)),
                        Math.max(bb.minZ, Math.min(player.getZ(), bb.maxZ)));

            case FEET:
                return new Vec3(entity.getX(), entity.getY() + 0.1, entity.getZ());

            case NEAREST_VECTOR:
            default:
                return nearestVectorPoint(player, entity);
        }
    }

    /**
     * Point on the opponent's hitbox nearest to the current look ray — samples
     * the crosshair ray and clamps each sample to the bounding box, keeping the
     * assist homing onto whatever part of the hitbox is under the crosshair.
     */
    private Vec3 nearestVectorPoint(LocalPlayer player, LivingEntity entity) {
        AABB bb = entity.getBoundingBox();
        Vec3 eyes = player.getEyePosition();

        double yawRad = Math.toRadians(player.getYRot());
        double pitchRad = Math.toRadians(player.getXRot());
        double cosPitch = Math.cos(pitchRad);
        Vec3 lookVec = new Vec3(-Math.sin(yawRad) * cosPitch, -Math.sin(pitchRad), Math.cos(yawRad) * cosPitch);

        double maxT = Math.max(range.getValue(), 4.0);
        double step = maxT / 15.0;
        double bestDistSq = Double.MAX_VALUE;
        Vec3 bestPoint = null;

        for (int i = 0; i <= 15; i++) {
            Vec3 rayPoint = eyes.add(lookVec.scale(i * step));
            Vec3 boxPoint = new Vec3(
                    Math.max(bb.minX, Math.min(rayPoint.x, bb.maxX)),
                    Math.max(bb.minY, Math.min(rayPoint.y, bb.maxY)),
                    Math.max(bb.minZ, Math.min(rayPoint.z, bb.maxZ)));

            double dSq = rayPoint.distanceToSqr(boxPoint);
            if (dSq < bestDistSq) {
                bestDistSq = dSq;
                bestPoint = boxPoint;
            }
        }

        if (bestPoint == null) {
            return new Vec3(entity.getX(), entity.getY() + entity.getEyeHeight() / 2.0, entity.getZ());
        }
        return bestPoint;
    }
}