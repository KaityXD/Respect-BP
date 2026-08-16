package kat.respect.b2.rotation;

import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;

/**
 * Rotates toward a fixed target yaw/pitch in mouse-pixel steps. Acceleration
 * modes (linear/cubic/angle-based) shape the step curve to look human.
 */
public class FixedRotationController extends MouseRotationController {
    public static final float UNSET_ROTATION = -999.0f;

    public float targetYaw;
    public float targetPitch;

    private boolean clampStepToRemaining;
    private boolean scaleAxesProportionally;
    private boolean restoreCapturedRotation;
    private boolean cubicAcceleration;
    private boolean linearAcceleration;
    private boolean angleBasedAcceleration;

    public FixedRotationController(float yaw, float pitch) {
        this.targetYaw = yaw;
        this.targetPitch = pitch;
    }

    public FixedRotationController(RotationAngles rotationAngles) {
        this(rotationAngles.getYaw(), rotationAngles.getPitch());
    }

    public float getTargetYaw() {
        return targetYaw;
    }

    public float getTargetPitch() {
        return targetPitch;
    }

    public void setTargetRotation(float yaw, float pitch) {
        this.targetYaw = yaw;
        this.targetPitch = pitch;
        setComplete(false);
    }

    public void setTargetRotation(RotationAngles rotationAngles) {
        setTargetRotation(rotationAngles.getYaw(), rotationAngles.getPitch());
    }

    public float getCurrentYaw() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player != null ? mc.player.getYRot() : 0.0f;
    }

    public float getCurrentPitch() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player != null ? mc.player.getXRot() : 0.0f;
    }

    public void setClampStepToRemaining(boolean enabled) {
        this.clampStepToRemaining = enabled;
    }

    public boolean isStepClampedToRemaining() {
        return clampStepToRemaining;
    }

    public void setScaleAxesProportionally(boolean enabled) {
        this.scaleAxesProportionally = enabled;
    }

    public boolean isAxisScalingEnabled() {
        return scaleAxesProportionally;
    }

    public void setRestoreCapturedRotation(boolean restore) {
        this.restoreCapturedRotation = restore;
    }

    public boolean shouldRestoreCapturedRotation() {
        return restoreCapturedRotation;
    }

    public void setCubicAcceleration(boolean enabled) {
        this.cubicAcceleration = enabled;
    }

    public boolean isCubicAccelerationEnabled() {
        return cubicAcceleration;
    }

    public void setLinearAcceleration(boolean enabled) {
        this.linearAcceleration = enabled;
    }

    public boolean isLinearAccelerationEnabled() {
        return linearAcceleration;
    }

    public void setAngleBasedAcceleration(boolean enabled) {
        this.angleBasedAcceleration = enabled;
    }

    public boolean isAngleBasedAccelerationEnabled() {
        return angleBasedAcceleration;
    }

    @Override
    public boolean updateYaw() {
        if (targetYaw == UNSET_ROTATION) {
            return true;
        }
        float mouseScale = getMouseScale();
        float predictedYaw = getCurrentYaw() + (int) pendingYawDelta * mouseScale * 0.15f;
        float predictedPitch = getCurrentPitch() - (int) (-pendingPitchDelta) * mouseScale * 0.15f;
        double yawError = Mth.wrapDegrees((targetYaw - predictedYaw) % 360.0f);
        double pitchError = Mth.wrapDegrees((targetPitch - predictedPitch) % 360.0f);
        double absoluteYawError = Math.abs(yawError);
        if (!isOutsideTolerance(absoluteYawError)) {
            return true;
        }
        double step = getSpeed() * 0.25;
        double axisRatio = absoluteYawError / Math.abs(pitchError);
        if (scaleAxesProportionally && axisRatio < 1.0) {
            step *= axisRatio;
        }
        step = applyYawAcceleration(step, absoluteYawError);
        pendingYawDelta = addPendingStep(pendingYawDelta, yawError, step);
        return false;
    }

    @Override
    public boolean updatePitch() {
        if (targetPitch == UNSET_ROTATION) {
            return true;
        }
        float currentPitch = getCurrentPitch() == -90.0f ? -89.99f : getCurrentPitch();
        float mouseScale = getMouseScale();
        float predictedYaw = getCurrentYaw() + (int) pendingYawDelta * mouseScale * 0.15f;
        float predictedPitch = currentPitch - (int) (-pendingPitchDelta) * mouseScale * 0.15f;
        double yawError = Mth.wrapDegrees((targetYaw - predictedYaw) % 360.0f);
        double pitchError = Mth.wrapDegrees((targetPitch - predictedPitch) % 360.0f);
        double absolutePitchError = Math.abs(pitchError);
        if (!isOutsideTolerance(absolutePitchError)) {
            return true;
        }
        double step = getSpeed() * 0.25;
        double axisRatio = absolutePitchError / Math.abs(yawError);
        if (scaleAxesProportionally && axisRatio < 1.0) {
            step *= axisRatio;
        }
        step = applyPitchAcceleration(step, absolutePitchError);
        pendingPitchDelta = addPendingStep(pendingPitchDelta, pitchError, step);
        return false;
    }

    @Override
    public void onPreMouseUpdate() {
        Minecraft mc = Minecraft.getInstance();
        if (shouldRestoreCapturedRotation() && mc.player != null) {
            if (mc.player.getYRot() != savedYaw) {
                mc.player.setYRot(savedYaw);
            }
            if (mc.player.yRotO != savedPreviousYaw) {
                mc.player.yRotO = savedPreviousYaw;
            }
            if (mc.player.getXRot() != savedPitch) {
                mc.player.setXRot(savedPitch);
            }
            if (mc.player.xRotO != savedPreviousPitch) {
                mc.player.xRotO = savedPreviousPitch;
            }
        }
    }

    protected double applyYawAcceleration(double step, double absoluteError) {
        if (angleBasedAcceleration) {
            return step * (225.0 + absoluteError) / 180.0;
        }
        if (linearAcceleration) {
            return step + absoluteError * 0.05;
        }
        if (!cubicAcceleration) {
            return step;
        }
        double normalizedError = absoluteError / 100.0;
        double shiftedError = normalizedError + 0.7;
        double multiplier = 0.4 + 2.0 * Math.pow(shiftedError, 3.0) + Math.pow(shiftedError, 2.0);
        return step * Math.min(Math.max(1.0, multiplier), 4.0);
    }

    protected double applyPitchAcceleration(double step, double absoluteError) {
        if (angleBasedAcceleration) {
            return step * (135.0 + absoluteError) / 90.0;
        }
        if (linearAcceleration) {
            return step + absoluteError * 0.05;
        }
        if (!cubicAcceleration) {
            return step;
        }
        double normalizedError = absoluteError / 75.0;
        double shiftedError = normalizedError + 0.7;
        double multiplier = 0.4 + 2.0 * Math.pow(shiftedError, 3.0) + Math.pow(shiftedError, 2.0);
        return step * Math.max(1.0, multiplier);
    }

    @Override
    protected float addPendingStep(float pendingDelta, double error, double step) {
        if (!clampStepToRemaining) {
            return (float) (error > 0.0 ? pendingDelta + step : pendingDelta - step);
        }
        double remainingSteps = Math.abs(error / (getMouseScale() * 0.15f));
        double appliedStep = Math.min(step, remainingSteps);
        return (float) (error > 0.0 ? pendingDelta + appliedStep : pendingDelta - appliedStep);
    }
}