package kat.respect.b2.util;

import kat.respect.b2.bridge.FreeLookBridge;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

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

    public void setTarget(Vec3 worldPos) {
        this.worldTargetX = worldPos.x;
        this.worldTargetY = worldPos.y;
        this.worldTargetZ = worldPos.z;
        recalculateTarget();
    }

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

    public void update() {
        long now = System.nanoTime();
        float deltaTime = lastFrameTime == -1L ? 1.0f / 60.0f
                : (now - lastFrameTime) / 1_000_000_000.0f;
        lastFrameTime = now;
        update(deltaTime);
    }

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
