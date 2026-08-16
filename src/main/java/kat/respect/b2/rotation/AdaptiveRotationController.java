package kat.respect.b2.rotation;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import java.util.Random;

/**
 * Adaptive controller: rotates toward a world-space point (recomputed every
 * update so moving targets are followed) with an optional yaw offset — the
 * HitFlick flick angle. In relative mode the rotation is expressed as an
 * offset from the player's real yaw, which gives the smooth mouse-step
 * "snap back" after a controller is released.
 */
public class AdaptiveRotationController extends FixedRotationController implements WorldPointRotationTarget {
    private static final RotationAngles ZERO_ROTATION = new RotationAngles(0.0f, 0.0f);

    private Vec3 target;
    private RotationAngles fixedTargetRotation;
    private float yawOffset;
    private boolean relativeMode;
    private boolean normalizeTargetYaw = true;
    private float currentYaw;
    private float currentPitch;
    private LocalPlayer referenceEntity;
    private Float referenceYawOverride;

    private float yawJitterPhase;
    private float pitchJitterPhase;
    private float yawJitterSpeed;
    private float pitchJitterSpeed;
    private float yawJitterAmplitude;
    private float pitchJitterAmplitude;
    private long lastJitterUpdateTime;

    private final Random random = new Random();

    public AdaptiveRotationController(float yaw, float pitch) {
        super(yaw, pitch);
        LocalPlayer player = Minecraft.getInstance().player;
        this.currentYaw = player != null ? player.getYRot() : yaw;
        this.currentPitch = player != null ? player.getXRot() : pitch;
        this.referenceEntity = player;
    }

    public AdaptiveRotationController() {
        this(RotationManager.INSTANCE.getManagedYaw(), RotationManager.INSTANCE.getManagedPitch());
    }

    public AdaptiveRotationController(Vec3 target) {
        this(0.0f, 0.0f);
        setTarget(target);
    }

    public float getReferenceYaw() {
        LocalPlayer reference = referenceEntity != null ? referenceEntity : Minecraft.getInstance().player;
        return referenceYawOverride != null
                ? referenceYawOverride
                : (reference != null ? reference.getYRot() : 0.0f);
    }

    public float getYawOffset() {
        return yawOffset;
    }

    public void setYawOffset(float yawOffset) {
        this.yawOffset = yawOffset;
    }

    public boolean isRelativeMode() {
        return relativeMode;
    }

    public boolean isNormalizeTargetYaw() {
        return normalizeTargetYaw;
    }

    public void setNormalizeTargetYaw(boolean normalizeTargetYaw) {
        this.normalizeTargetYaw = normalizeTargetYaw;
    }

    public void setReferenceEntity(LocalPlayer referenceEntity) {
        this.referenceEntity = referenceEntity;
    }

    public void setReferenceYawOverride(Float yawOverride) {
        this.referenceYawOverride = yawOverride;
    }

    @Override
    public float getCurrentYaw() {
        return currentYaw;
    }

    @Override
    public float getCurrentPitch() {
        return currentPitch;
    }

    public void setCurrentYaw(float yaw) {
        this.currentYaw = yaw;
    }

    public void setCurrentPitch(float pitch) {
        this.currentPitch = pitch;
    }

    @Override
    public Vec3 getTarget() {
        return target;
    }

    @Override
    public void setTarget(Vec3 target) {
        this.fixedTargetRotation = null;
        this.target = target;
        setComplete(false);
    }

    @Override
    public void setTargetRotation(float yaw, float pitch) {
        this.target = null;
        super.setTargetRotation(yaw, pitch);
    }

    /** Rotation from the reference eye position to the target point. */
    public RotationAngles calculateRotation(Vec3 target) {
        LocalPlayer reference = referenceEntity != null ? referenceEntity : Minecraft.getInstance().player;
        if (reference == null) {
            return new RotationAngles(0.0f, 0.0f);
        }
        return RotationVectorMath.calculateRotation(reference.getEyePosition(), target, getCurrentYaw(), false);
    }

    public void refreshTargetRotation() {
        if (relativeMode) {
            setTargetRotation(ZERO_ROTATION);
            return;
        }
        RotationAngles targetRotation = null;
        if (target != null) {
            targetRotation = calculateRotation(target);
        } else if (fixedTargetRotation != null) {
            targetRotation = fixedTargetRotation;
        }
        if (targetRotation != null) {
            if (yawOffset != 0.0f) {
                setTargetRotation(targetRotation.getYaw() + yawOffset, targetRotation.getPitch());
            } else {
                setTargetRotation(targetRotation);
            }
        }
    }

    @Override
    public void update(LocalPlayer player, boolean screenOpen) {
        if (player == null || screenOpen) {
            return;
        }
        refreshTargetRotation();
        boolean yawComplete = updateYaw();
        boolean pitchComplete = updatePitch();
        boolean rotationComplete = yawComplete && pitchComplete
                && Math.abs(pendingYawDelta) < 1.0f
                && Math.abs(pendingPitchDelta) < 1.0f;
        if (!relativeMode && rotationComplete && !shouldRetainAfterCompletion()) {
            setRelativeMode(true);
        } else {
            setComplete(rotationComplete);
        }
    }

    @Override
    protected void applyMouseDelta(float yawDelta, float pitchDelta) {
        currentYaw += yawDelta * 0.15f;
        currentPitch = Mth.clamp(currentPitch - pitchDelta * 0.15f, -90.0f, 90.0f);
        renderedYaw = currentYaw;
        renderedPitch = currentPitch;
    }

    public float getRenderedYaw() {
        LocalPlayer reference = referenceEntity != null ? referenceEntity : Minecraft.getInstance().player;
        if (relativeMode) {
            return (reference != null ? reference.getYRot() : 0.0f) + currentYaw;
        }
        return currentYaw;
    }

    public float getRenderedPitch() {
        LocalPlayer reference = referenceEntity != null ? referenceEntity : Minecraft.getInstance().player;
        float renderedPitch = relativeMode ? (reference != null ? reference.getXRot() : 0.0f) + currentPitch : currentPitch;
        return Mth.clamp(renderedPitch, -90.0f, 90.0f);
    }

    @Override
    public boolean shouldRetainAfterCompletion() {
        return !relativeMode;
    }

    public void setRelativeMode(boolean relativeMode) {
        if (this.relativeMode != relativeMode) {
            LocalPlayer reference = referenceEntity != null ? referenceEntity : Minecraft.getInstance().player;
            if (reference != null) {
                if (relativeMode) {
                    referenceYawOverride = null;
                    float yawDifference = reference.getYRot() - currentYaw;
                    float pitchDifference = reference.getXRot() - currentPitch;
                    float yawNormalizationOffset = 0.0f;
                    while (yawDifference + yawNormalizationOffset > 180.0f) {
                        yawNormalizationOffset -= 360.0f;
                    }
                    while (yawDifference + yawNormalizationOffset < -180.0f) {
                        yawNormalizationOffset += 360.0f;
                    }
                    if (yawNormalizationOffset != 0.0f) {
                        reference.setYRot(reference.getYRot() + yawNormalizationOffset);
                        reference.yHeadRot = reference.yHeadRot + yawNormalizationOffset;
                        reference.yRotO = reference.yRotO + yawNormalizationOffset;
                        reference.yBodyRot = reference.yBodyRot + yawNormalizationOffset;
                    }
                    currentYaw = Mth.wrapDegrees(-yawDifference);
                    currentPitch = Mth.clamp(-pitchDifference, -90.0f, 90.0f);
                } else {
                    currentYaw += reference.getYRot();
                    currentPitch = Mth.clamp(currentPitch + reference.getXRot(), -90.0f, 90.0f);
                }
            }
            setComplete(false);
        }
        this.relativeMode = relativeMode;
    }

    @Override
    public void onPostRenderTick() {
        if (relativeMode && referenceEntity == null) {
            LocalPlayer player = Minecraft.getInstance().player;
            if (player == null) {
                return;
            }
            float playerYawDelta = player.getYRot() - savedYaw;
            float playerPitchDelta = player.getXRot() - savedPitch;
            float remainingYaw = Math.abs(currentYaw - playerYawDelta);
            if (remainingYaw < Math.abs(currentYaw)) {
                currentYaw -= playerYawDelta;
            }
            float remainingPitch = Math.abs(currentPitch - playerPitchDelta);
            if (remainingPitch < Math.abs(currentPitch)) {
                currentPitch -= playerPitchDelta;
            }
        }
    }

    private void updateJitter() {
        long currentTime = System.currentTimeMillis();
        if (currentTime - lastJitterUpdateTime > 200 + random.nextInt(300)) {
            lastJitterUpdateTime = currentTime;
            yawJitterSpeed = 0.05f + random.nextFloat() * 0.15f;
            pitchJitterSpeed = 0.04f + random.nextFloat() * 0.12f;
            yawJitterAmplitude = 0.15f + random.nextFloat() * 0.25f;
            pitchJitterAmplitude = 0.1f + random.nextFloat() * 0.2f;
        }
        yawJitterPhase += yawJitterSpeed;
        pitchJitterPhase += pitchJitterSpeed;
        if (yawJitterPhase > (float) Math.PI * 2) {
            yawJitterPhase -= (float) Math.PI * 2;
        }
        if (pitchJitterPhase > (float) Math.PI * 2) {
            pitchJitterPhase -= (float) Math.PI * 2;
        }
    }

    public void updateJitter(float partialTicks) {
        updateJitter();
        currentYaw += calculateYawJitter() * partialTicks;
        currentPitch = Mth.clamp(currentPitch + calculatePitchJitter() * partialTicks, -90.0f, 90.0f);
    }

    private float calculateYawJitter() {
        float primaryWave = (float) (Math.sin(yawJitterPhase) * yawJitterAmplitude);
        float secondaryWave = (float) (Math.sin(yawJitterPhase * 2.7f + 1.3f) * yawJitterAmplitude * 0.3);
        return primaryWave + secondaryWave;
    }

    private float calculatePitchJitter() {
        float primaryWave = (float) (Math.sin(pitchJitterPhase) * pitchJitterAmplitude);
        float secondaryWave = (float) (Math.sin(pitchJitterPhase * 3.1f + 0.7f) * pitchJitterAmplitude * 0.25);
        return primaryWave + secondaryWave;
    }

    public void copyFrom(AdaptiveRotationController source) {
        this.currentYaw = source.currentYaw;
        this.currentPitch = source.currentPitch;
        this.targetYaw = source.targetYaw;
        this.targetPitch = source.targetPitch;
        this.pendingYawDelta = source.pendingYawDelta;
        this.pendingPitchDelta = source.pendingPitchDelta;
        this.yawDistance = source.yawDistance;
        this.pitchDistance = source.pitchDistance;
        this.setRestoreCapturedRotation(source.shouldRestoreCapturedRotation());
        this.setClampStepToRemaining(source.isStepClampedToRemaining());
        this.setScaleAxesProportionally(source.isAxisScalingEnabled());
        this.setAngleBasedAcceleration(source.isAngleBasedAccelerationEnabled());
        this.setLinearAcceleration(source.isLinearAccelerationEnabled());
        this.setCubicAcceleration(source.isCubicAccelerationEnabled());
        this.setRetainAfterCompletion(source.shouldRetainAfterCompletion());
        this.setComplete(source.isComplete());
        this.speed = source.speed;
        this.tolerance = source.tolerance;
        this.relativeMode = source.relativeMode;
        this.referenceYawOverride = source.referenceYawOverride;
    }
}