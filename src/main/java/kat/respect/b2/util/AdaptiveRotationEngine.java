package kat.respect.b2.util;

import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;

import java.util.Random;

/**
 * Port of Kat's client (Vape 4.21) rotation math, adapted for Starware / Respect-v2.
 *
 * <p>Core innovations from Vape's FixedRotationController + AdaptiveRotationController:</p>
 * <ul>
 *   <li>Exact Minecraft sensitivity formula: {@code sensBase = sens * 0.6 + 0.2}, {@code scale = base³ * 8.0}</li>
 *   <li>Step-quantized tolerance: checks whether you'll be in tolerance after pending deltas
 *       are applied, not just current position</li>
 *   <li>Three acceleration profiles: angle-based, linear, cubic — each progressively more
 *       aggressive at long range while staying smooth up close</li>
 *   <li>Axis-proportional scaling: the slower axis gets proportionally slower movement so both
 *       arrive at the target simultaneously</li>
 *   <li>Predicted-position tolerance: predicts position after pending deltas are flushed,
 *       preventing false "arrived" signals while mouse is still moving</li>
 *   <li>Dual sine-wave jitter: primary + secondary sine waves at different frequencies and
 *       phases, with amplitude/speed randomized every 200-500ms</li>
 *   <li>Step-clamp: optionally prevents overshooting by clamping step to remaining distance</li>
 * </ul>
 */
public class AdaptiveRotationEngine {

    public enum AccelerationMode {
        /** Default constant speed: {@code step = speed * 0.25} */
        NONE,
        /**
         * Scales speed by angular distance — faster the further you are.
         * Yaw: {@code step * (225 + absError) / 180}, Pitch: {@code step * (135 + absError) / 90}
         */
        ANGLE_BASED,
        /**
         * Adds a constant bonus per degree of remaining error.
         * {@code step + absError * 0.05}
         */
        LINEAR,
        /**
         * Cubic curve: gentle at short range, aggressive at long range.
         * Yaw: {@code step * max(1, 0.4 + 2*(errN+0.7)³ + (errN+0.7)²)}, caps at 4x.
         * Pitch: {@code step * max(1, 0.4 + 2*(errN+0.7)³ + (errN+0.7)²)}, no cap.
         */
        CUBIC
    }

    private static final Minecraft mc = Minecraft.getInstance();

    // --- Accumulated fractional mouse deltas (applied in integer steps) ---
    private float pendingYawDelta;
    private float pendingPitchDelta;

    // --- Target ---
    private float targetYaw = 0f;
    private float targetPitch = 0f;
    private static final float UNSET_ROTATION = -999.0f;

    // --- World-space target (continuously tracked, recalculated each tick) ---
    private double worldTargetX = Double.NaN;
    private double worldTargetY = Double.NaN;
    private double worldTargetZ = Double.NaN;

    // --- Config ---
    private float speed = 1.0f;
    private float tolerance = 3.0f;
    private boolean clampStepToRemaining = true;
    private boolean scaleAxesProportionally = true;
    private AccelerationMode accelerationMode = AccelerationMode.CUBIC;
    private boolean complete = true;

    // --- Current managed rotation ---
    private float currentYaw = 0f;
    private float currentPitch = 0f;

    // --- Jitter ---
    private final Random random = new Random();
    private boolean jitterEnabled = true;
    private float yawJitterPhase = 0f;
    private float pitchJitterPhase = 0f;
    private float yawJitterSpeed = 0f;
    private float pitchJitterSpeed = 0f;
    private float yawJitterAmplitude = 0f;
    private float pitchJitterAmplitude = 0f;
    private long lastJitterUpdateTime = 0L;

    // --- Distance tracking ---
    private float yawDistance = 0f;
    private float pitchDistance = 0f;

    // --- Previous render rotation for interpolation ---
    private float previousYaw = 0f;
    private float previousPitch = 0f;

    // ===================================================================
    //  Construction
    // ===================================================================

    public AdaptiveRotationEngine() {
        if (mc.player != null) {
            this.currentYaw = mc.player.getYRot();
            this.currentPitch = mc.player.getXRot();
        }
    }

    /**
     * Reset the engine for a fresh activation sequence.
     * Seeds the current position from the player's live rotation.
     */
    public void reset() {
        this.complete = true;
        this.pendingYawDelta = 0f;
        this.pendingPitchDelta = 0f;
        this.targetYaw = UNSET_ROTATION;
        this.targetPitch = UNSET_ROTATION;
        this.yawDistance = 0f;
        this.pitchDistance = 0f;
        this.lastJitterUpdateTime = 0L;
        if (mc.player != null) {
            this.currentYaw = mc.player.getYRot();
            this.currentPitch = mc.player.getXRot();
        }
    }

    // ===================================================================
    //  Configuration (fluent)
    // ===================================================================

    public AdaptiveRotationEngine setSpeed(float speed) { this.speed = speed; return this; }
    public AdaptiveRotationEngine setTolerance(float tolerance) { this.tolerance = tolerance; return this; }
    public AdaptiveRotationEngine setClampStepToRemaining(boolean v) { this.clampStepToRemaining = v; return this; }
    public AdaptiveRotationEngine setScaleAxesProportionally(boolean v) { this.scaleAxesProportionally = v; return this; }
    public AdaptiveRotationEngine setAccelerationMode(AccelerationMode mode) { this.accelerationMode = mode; return this; }
    public AdaptiveRotationEngine setJitterEnabled(boolean v) { this.jitterEnabled = v; return this; }
    public AdaptiveRotationEngine setCurrentYaw(float yaw) { this.currentYaw = yaw; return this; }
    public AdaptiveRotationEngine setCurrentPitch(float pitch) { this.currentPitch = pitch; return this; }

    public boolean isComplete() { return complete; }
    public float getCurrentYaw() { return currentYaw; }
    public float getCurrentPitch() { return currentPitch; }
    public float getPreviousYaw() { return previousYaw; }
    public float getPreviousPitch() { return previousPitch; }
    public float getTargetYaw() { return targetYaw; }
    public float getTargetPitch() { return targetPitch; }
    public float getYawDistance() { return yawDistance; }
    public float getPitchDistance() { return pitchDistance; }
    public float getPendingYawDelta() { return pendingYawDelta; }
    public float getPendingPitchDelta() { return pendingPitchDelta; }

    // ===================================================================
    //  Target setting
    // ===================================================================

    /** Set the absolute rotation target. Activates the engine if it was idle. */
    public void setTarget(float yaw, float pitch) {
        this.targetYaw = yaw;
        this.targetPitch = Mth.clamp(pitch, -90f, 90f);
        this.worldTargetX = Double.NaN; // clear world target — using absolute angles
        this.complete = false;
    }

    /**
     * Set a world-space target that the engine continuously recalculates toward.
     * <p>Unlike {@link #setTarget(float, float)} which fixes the angles once, this
     * recalculates yaw/pitch from the player's current eye position every tick,
     * so the rotation follows the target even as the player moves.</p>
     */
    public void setWorldTarget(double x, double y, double z) {
        this.worldTargetX = x;
        this.worldTargetY = y;
        this.worldTargetZ = z;
        this.complete = false;
        // Immediately compute initial angles so update() has a target on the first tick
        recalcWorldTarget();
    }

    /** Recalculate angles from the stored world target. Called automatically by update(). */
    private void recalcWorldTarget() {
        if (Double.isNaN(worldTargetX) || mc.player == null) return;
        var eyes = mc.player.getEyePosition();
        float[] rots = getRotations(eyes.x, eyes.y, eyes.z, worldTargetX, worldTargetY, worldTargetZ);
        this.targetYaw = rots[0];
        this.targetPitch = Mth.clamp(rots[1], -90f, 90f);
    }

    /** Returns true if a world-space target is currently set. */
    public boolean hasWorldTarget() {
        return !Double.isNaN(worldTargetX);
    }

    /** Clear both axis targets (engine becomes idle). */
    public void clearTarget() {
        this.targetYaw = UNSET_ROTATION;
        this.targetPitch = UNSET_ROTATION;
        this.worldTargetX = Double.NaN;
        this.complete = true;
    }

    // ===================================================================
    //  Per-tick update (core port from Fixed/AdaptiveRotationController)
    // ===================================================================

    /**
     * Advance the rotation controller by one tick.
     * <p>Call this once per client tick before motion/packet events.</p>
     *
     * @return true if the rotation is now complete (both axes within tolerance AND
     *         pending deltas flushed below 1.0f)
     */
    public boolean update() {
        return update(1);
    }

    /**
     * Advance the rotation controller by {@code iterations} steps.
     * <p>In Kat's client, the RotationManager runs ~50 controller updates per tick
     * (sensitivity-normalized). For SILENT mode, pass enough iterations to converge
     * in a single tick. For CAMERA mode, 1–3 iterations gives smooth animation.</p>
     *
     * @param iterations number of update steps to run (capped at 200 for safety)
     * @return true if the rotation is complete after all iterations
     */
    public boolean update(int iterations) {
        if (mc.player == null || mc.screen != null) return complete;

        // Recalculate angles from world target (once, before any movement)
        recalcWorldTarget();

        // Save previous for render interpolation (once, before any movement)
        this.previousYaw = this.currentYaw;
        this.previousPitch = this.currentPitch;

        // Update jitter parameters once per tick
        if (jitterEnabled) updateJitter();

        // Clamp iterations for safety
        int steps = Math.min(iterations, 200);

        for (int i = 0; i < steps; i++) {
            // Advance each axis
            boolean yawComplete = updateYaw();
            boolean pitchComplete = updatePitch();

            if (yawComplete && pitchComplete
                    && Math.abs(pendingYawDelta) < 1.0f
                    && Math.abs(pendingPitchDelta) < 1.0f) {
                this.complete = true;
                flushPendingMovement();
                break;
            }

            // Flush pending deltas into current rotation as integer mouse steps
            flushPendingMovement();

            // If we've converged, stop early
            if (this.complete) break;
        }

        return this.complete;
    }

    // ===================================================================
    //  Axis update logic (ported from FixedRotationController)
    // ===================================================================

    private boolean updateYaw() {
        if (targetYaw == UNSET_ROTATION) return true;

        float mouseScale = getMouseScale();
        // Predict where we'll be after current pending deltas are applied
        float predictedYaw = currentYaw + (float) (int) pendingYawDelta * mouseScale * 0.15f;
        float predictedPitch = currentPitch + (float) (int) pendingPitchDelta * mouseScale * 0.15f;

        double yawError = Mth.wrapDegrees(targetYaw - predictedYaw);
        double pitchError = targetPitch - predictedPitch;
        double absoluteYawError = Math.abs(yawError);

        if (!isOutsideTolerance(absoluteYawError)) return true;

        double step = speed * 0.25;
        double axisRatio = absoluteYawError / Math.max(Math.abs(pitchError), 0.001);
        if (scaleAxesProportionally && axisRatio < 1.0) {
            step *= axisRatio; // yaw is the slower axis, scale it down
        }
        step = applyYawAcceleration(step, absoluteYawError);
        pendingYawDelta = addPendingStep(pendingYawDelta, yawError, step);
        return false;
    }

    private boolean updatePitch() {
        if (targetPitch == UNSET_ROTATION) return true;

        // Clamp current pitch to avoid singularity at ±90
        float effectivePitch = currentPitch == -90f ? -89.99f : (currentPitch == 90f ? 89.99f : currentPitch);

        float mouseScale = getMouseScale();
        float predictedYaw = currentYaw + (float) (int) pendingYawDelta * mouseScale * 0.15f;
        float predictedPitch = effectivePitch + (float) (int) pendingPitchDelta * mouseScale * 0.15f;

        double yawError = Mth.wrapDegrees(targetYaw - predictedYaw);
        double pitchError = targetPitch - predictedPitch;
        double absolutePitchError = Math.abs(pitchError);

        if (!isOutsideTolerance(absolutePitchError)) return true;

        double step = speed * 0.25;
        double axisRatio = absolutePitchError / Math.max(Math.abs(yawError), 0.001);
        if (scaleAxesProportionally && axisRatio < 1.0) {
            step *= axisRatio; // pitch is the slower axis, scale it down
        }
        step = applyPitchAcceleration(step, absolutePitchError);
        pendingPitchDelta = addPendingStep(pendingPitchDelta, pitchError, step);
        return false;
    }

    // ===================================================================
    //  Flush pending deltas → apply virtual mouse movement
    // ===================================================================

    private void flushPendingMovement() {
        // Apply jitter to pending deltas
        if (jitterEnabled) {
            float jitterYaw = calculateYawJitter();
            float jitterPitch = calculatePitchJitter();
            pendingYawDelta += jitterYaw;
            pendingPitchDelta += jitterPitch;
        }

        int yawSteps = (int) pendingYawDelta;
        int pitchSteps = (int) pendingPitchDelta;
        float remainingYaw = pendingYawDelta - (float) yawSteps;
        float remainingPitch = pendingPitchDelta - (float) pitchSteps;

        float mouseScale = getMouseScale();

        // Convert integer mouse steps → angular degrees
        // Each mouse step moves the camera by mouseScale * 0.15 degrees
        float yawDelta = (float) yawSteps * mouseScale;
        float pitchDelta = (float) pitchSteps * mouseScale;

        // Apply to current managed rotation
        this.currentYaw += yawDelta * 0.15f;
        this.currentPitch += pitchDelta * 0.15f;
        this.currentPitch = Mth.clamp(this.currentPitch, -90f, 90f);

        // Track total angular distance traveled (scaled for display)
        this.yawDistance += Math.abs(yawDelta * 0.15f);
        this.pitchDistance += Math.abs(pitchDelta * 0.15f);

        // Carry fractional remainder to next tick
        this.pendingYawDelta = remainingYaw;
        this.pendingPitchDelta = remainingPitch;
    }

    // ===================================================================
    //  Mouse sensitivity math (exact Minecraft formula, ported from Vape)
    // ===================================================================

    /**
     * Compute the Minecraft mouse sensitivity scale factor.
     * <p>Formula: {@code base = sens * 0.6 + 0.2; scale = base³ * 8.0}</p>
     * <p>This normalizes rotation speed so it feels the same regardless of the
     * player's sensitivity setting.</p>
     */
    public static float getMouseScale() {
        if (mc.options == null || mc.options.sensitivity() == null) return 0.43307877f; // default at 50% sens
        float sensitivityBase = mc.options.sensitivity().get().floatValue() * 0.6f + 0.2f;
        return sensitivityBase * sensitivityBase * sensitivityBase * 8.0f;
    }

    /**
     * Compute the time scale for sensitivity normalization.
     * <p>This normalizes the number of controller updates per tick so that rotation
     * speed is consistent across different sensitivity settings.</p>
     */
    public static float getSensitivityTimeScale() {
        float sensitivityBase = mc.options != null && mc.options.sensitivity() != null
                ? mc.options.sensitivity().get().floatValue() * 0.6f + 0.2f
                : 0.5f;
        float currentScale = sensitivityBase * sensitivityBase * sensitivityBase * 8.0f;
        float referenceBase = 0.5f;
        float referenceScale = referenceBase * referenceBase * referenceBase * 8.0f;
        return referenceScale / currentScale;
    }

    // ===================================================================
    //  Tolerance (step-quantization aware, ported from FixedRotationController)
    // ===================================================================

    /**
     * Check whether the absolute angular error is within tolerance.
     * <p>This is <b>step-quantized</b>: it rounds to the nearest mouse step so we
     * don't falsely claim "complete" when the error rounds up to 1+ steps away.</p>
     */
    private boolean isOutsideTolerance(double absoluteError) {
        float rotationPerStep = getMouseScale() * 0.15f;
        long stepsToTarget = Math.round(absoluteError / rotationPerStep);
        long toleranceSteps = Math.max(Math.round(tolerance / rotationPerStep), 0L);
        return stepsToTarget > toleranceSteps;
    }

    // ===================================================================
    //  Acceleration profiles (ported from FixedRotationController)
    // ===================================================================

    private double applyYawAcceleration(double step, double absoluteError) {
        return switch (accelerationMode) {
            case ANGLE_BASED -> step * (225.0 + absoluteError) / 180.0;
            case LINEAR -> step + absoluteError * 0.05;
            case CUBIC -> {
                double normalizedError = absoluteError / 100.0;
                double shiftedError = normalizedError + 0.7;
                double multiplier = 0.4 + 2.0 * Math.pow(shiftedError, 3.0) + Math.pow(shiftedError, 2.0);
                yield step * Mth.clamp(multiplier, 1.0, 4.0);
            }
            default -> step; // NONE
        };
    }

    private double applyPitchAcceleration(double step, double absoluteError) {
        return switch (accelerationMode) {
            case ANGLE_BASED -> step * (135.0 + absoluteError) / 90.0;
            case LINEAR -> step + absoluteError * 0.05;
            case CUBIC -> {
                double normalizedError = absoluteError / 75.0;
                double shiftedError = normalizedError + 0.7;
                double multiplier = 0.4 + 2.0 * Math.pow(shiftedError, 3.0) + Math.pow(shiftedError, 2.0);
                yield step * Math.max(1.0, multiplier);
            }
            default -> step; // NONE
        };
    }

    // ===================================================================
    //  Pending step accumulation (ported from FixedRotationController)
    // ===================================================================

    /**
     * Accumulate a step toward the target into the pending delta.
     * <p>If {@code clampStepToRemaining} is set, the step is capped so we never
     * overshoot the target. Otherwise it always adds the full step, which creates
     * a natural-looking overshoot+correction behavior.</p>
     */
    private float addPendingStep(float pendingDelta, double error, double step) {
        if (!clampStepToRemaining) {
            return error > 0.0 ? pendingDelta + (float) step : pendingDelta - (float) step;
        }
        double remainingSteps = Math.abs(error / (getMouseScale() * 0.15f));
        double appliedStep = Math.min(step, remainingSteps);
        return error > 0.0 ? pendingDelta + (float) appliedStep : pendingDelta - (float) appliedStep;
    }

    // ===================================================================
    //  Jitter engine (ported from AdaptiveRotationController)
    // ===================================================================

    /**
     * Randomize jitter parameters every 200-500ms.
     * Uses dual sine waves per axis — the primary wave provides the main jitter
     * and the secondary adds subtle irregularity at a different frequency.
     */
    private void updateJitter() {
        long currentTime = System.currentTimeMillis();
        if (currentTime - lastJitterUpdateTime > (long) (200 + random.nextInt(300))) {
            lastJitterUpdateTime = currentTime;
            yawJitterSpeed = 0.05f + random.nextFloat() * 0.15f;
            pitchJitterSpeed = 0.04f + random.nextFloat() * 0.12f;
            yawJitterAmplitude = 0.15f + random.nextFloat() * 0.25f;
            pitchJitterAmplitude = 0.1f + random.nextFloat() * 0.2f;
        }
        yawJitterPhase += yawJitterSpeed;
        pitchJitterPhase += pitchJitterSpeed;
        if (yawJitterPhase > Math.PI * 2) yawJitterPhase -= (float) (Math.PI * 2);
        if (pitchJitterPhase > Math.PI * 2) pitchJitterPhase -= (float) (Math.PI * 2);
    }

    /** Dual sine-wave yaw jitter: primary + secondary at 2.7x freq with 1.3 phase offset. */
    private float calculateYawJitter() {
        float primaryWave = (float) (Math.sin(yawJitterPhase) * yawJitterAmplitude);
        float secondaryWave = (float) (Math.sin(yawJitterPhase * 2.7f + 1.3f) * yawJitterAmplitude * 0.3);
        return primaryWave + secondaryWave;
    }

    /** Dual sine-wave pitch jitter: primary + secondary at 3.1x freq with 0.7 phase offset. */
    private float calculatePitchJitter() {
        float primaryWave = (float) (Math.sin(pitchJitterPhase) * pitchJitterAmplitude);
        float secondaryWave = (float) (Math.sin(pitchJitterPhase * 3.1f + 0.7f) * pitchJitterAmplitude * 0.25);
        return primaryWave + secondaryWave;
    }

    // ===================================================================
    //  Static helpers
    // ===================================================================

    /** Compute yaw/pitch from an eye position to a world point. */
    public static float[] getRotations(double eyeX, double eyeY, double eyeZ,
                                        double targetX, double targetY, double targetZ) {
        double dx = targetX - eyeX;
        double dy = targetY - eyeY;
        double dz = targetZ - eyeZ;
        double distXZ = Math.sqrt(dx * dx + dz * dz);
        float yaw = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90f;
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, distXZ));
        return new float[]{yaw, pitch};
    }

    /** Wrapped angle difference in [-180, 180]. */
    public static float angleDiff(float a, float b) {
        return ((((a - b) % 360f) + 540f) % 360f) - 180f;
    }
}
