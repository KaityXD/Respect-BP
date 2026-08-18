package kat.respect.b2.util;

import kat.respect.b2.bridge.FreeLookBridge;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * Frame-driven smooth rotation — the same math the reference camera-mode macro
 * uses: real frame delta time, degrees-per-second speed and an ease-out curve,
 * advanced once per rendered frame so there is no tick stepping.
 *
 * <p>The current rotation is applied to the real view: the FreeLook camera when
 * it owns the view (see {@link FreeLookBridge}), otherwise the player body.
 * A world-space target is re-resolved every frame from the player's live eye
 * position, so the rotation keeps tracking the point even while walking.</p>
 */
public final class SmoothRotation {

    private static final Minecraft mc = Minecraft.getInstance();

    private float currentYaw;
    private float currentPitch;
    private float targetYaw;
    private float targetPitch;
    private float startYaw;
    private float startPitch;
    private float rotationProgress;
    private float totalRotationDistance;
    private boolean needsRotation;

    private double worldTargetX = Double.NaN;
    private double worldTargetY;
    private double worldTargetZ;

    private float speed = 180.0f;
    private float easingStrength = 3.0f;
    private float tolerance = 1.5f;

    private long lastFrameTime = -1L;

    public SmoothRotation() {
        reset();
    }

    // ===================================================================
    //  Configuration
    // ===================================================================

    public SmoothRotation setSpeed(float degPerSecond) {
        this.speed = Math.max(1.0f, degPerSecond);
        return this;
    }

    public SmoothRotation setEasingStrength(float strength) {
        this.easingStrength = Math.max(0.1f, strength);
        return this;
    }

    public SmoothRotation setTolerance(float tolerance) {
        this.tolerance = Math.max(0.05f, tolerance);
        return this;
    }

    /** Reseeds the rotation from the player's live view and drops any target. */
    public void reset() {
        if (mc.player != null) {
            currentYaw = mc.player.getYRot();
            currentPitch = mc.player.getXRot();
        }
        targetYaw = currentYaw;
        targetPitch = currentPitch;
        startYaw = currentYaw;
        startPitch = currentPitch;
        rotationProgress = 1.0f;
        totalRotationDistance = 0.1f;
        needsRotation = false;
        worldTargetX = Double.NaN;
        lastFrameTime = -1L;
    }

    // ===================================================================
    //  Targeting
    // ===================================================================

    /** Aims at a world-space point, re-resolved from the eye position every frame. */
    public void setTarget(Vec3 worldPos) {
        this.worldTargetX = worldPos.x;
        this.worldTargetY = worldPos.y;
        this.worldTargetZ = worldPos.z;
        recalculateTarget();
    }

    /** Aims at fixed absolute angles. */
    public void setTargetAngles(float yaw, float pitch) {
        this.worldTargetX = Double.NaN;
        this.targetYaw = yaw;
        this.targetPitch = Mth.clamp(pitch, -90.0f, 90.0f);
        beginRotation();
    }

    private void recalculateTarget() {
        if (Double.isNaN(worldTargetX) || mc.player == null) {
            return;
        }
        float[] rots = RotationUtils.calculate(mc.player.getEyePosition(),
                new Vec3(worldTargetX, worldTargetY, worldTargetZ));
        this.targetYaw = rots[0];
        this.targetPitch = Mth.clamp(rots[1], -90.0f, 90.0f);
        beginRotation();
    }

    private void beginRotation() {
        startYaw = currentYaw;
        startPitch = currentPitch;
        float yawDiff = Math.abs(Mth.wrapDegrees(targetYaw - startYaw));
        float pitchDiff = Math.abs(targetPitch - startPitch);
        totalRotationDistance = (float) Math.sqrt(yawDiff * yawDiff + pitchDiff * pitchDiff);
        if (totalRotationDistance < 0.1f) {
            totalRotationDistance = 0.1f;
        }
        rotationProgress = 0.0f;
        needsRotation = true;
    }

    // ===================================================================
    //  Per-frame advance
    // ===================================================================

    /** Advances the rotation with the real frame delta time. Call once per rendered frame. */
    public void update() {
        long now = System.nanoTime();
        float deltaTime = lastFrameTime == -1L ? 1.0f / 60.0f
                : (now - lastFrameTime) / 1_000_000_000.0f;
        lastFrameTime = now;
        update(deltaTime);
    }

    /** Advances the rotation by {@code deltaSeconds}. */
    public void update(float deltaSeconds) {
        if (!needsRotation) {
            return;
        }
        float deltaTime = Math.min(deltaSeconds, 0.05f);
        recalculateTarget();

        float progressIncrement = (speed * deltaTime) / totalRotationDistance;
        rotationProgress = Math.min(rotationProgress + progressIncrement, 1.0f);

        float eased = 1.0f - (float) Math.pow(1.0f - rotationProgress, easingStrength);
        float yawDiff = Mth.wrapDegrees(targetYaw - startYaw);
        currentYaw = Mth.wrapDegrees(startYaw + yawDiff * eased);
        currentPitch = Mth.clamp(startPitch + (targetPitch - startPitch) * eased, -90.0f, 90.0f);
    }

    // ===================================================================
    //  State
    // ===================================================================

    public boolean isActive() {
        return needsRotation;
    }

    public boolean isDone() {
        return !needsRotation
                || (Math.abs(Mth.wrapDegrees(targetYaw - currentYaw)) < tolerance
                && Math.abs(targetPitch - currentPitch) < tolerance);
    }

    public float getYaw() {
        return currentYaw;
    }

    public float getPitch() {
        return currentPitch;
    }

    /**
     * Applies the current rotation to the real view: the FreeLook camera when
     * it owns the view, and the player body either way (so move packets and
     * raycasts follow the aim).
     */
    public void apply() {
        if (mc.player == null) {
            return;
        }
        mc.player.setYRot(currentYaw);
        mc.player.yRotO = currentYaw;
        mc.player.setXRot(currentPitch);
        mc.player.xRotO = currentPitch;
        FreeLookBridge.steerCamera(currentYaw, currentPitch);
    }
}