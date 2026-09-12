package kat.respect.b2.rotation;

import net.minecraft.client.player.LocalPlayer;

import java.util.Random;

public abstract class MouseRotationController {
    public float tolerance = 3.0f;
    public float speed = 1.0f;

    public float savedYaw;
    public float savedPitch;
    public float savedPreviousYaw;
    public float savedPreviousPitch;

    public float renderedYaw;
    public float renderedPitch;

    public float pendingYawDelta;
    public float pendingPitchDelta;
    public float yawDistance;
    public float pitchDistance;

    private boolean complete;
    private boolean retainAfterCompletion;

    private boolean randomizeMovement;
    private int jitterTicks;
    private int yawJitterDirection;
    private int pitchJitterDirection;
    private int yawJitter;
    private int pitchJitter;
    private long lastJitterTime = -1L;

    private final Random random = new Random();

    public boolean isComplete() {
        return complete;
    }

    public void setComplete(boolean complete) {
        this.complete = complete;
    }

    public boolean shouldRetainAfterCompletion() {
        return retainAfterCompletion;
    }

    public void setRetainAfterCompletion(boolean retainAfterCompletion) {
        this.retainAfterCompletion = retainAfterCompletion;
    }

    public float getSpeed() {
        return speed;
    }

    public MouseRotationController setSpeed(float speed) {
        this.speed = speed;
        return this;
    }

    public MouseRotationController setTolerance(float tolerance) {
        this.tolerance = tolerance;
        return this;
    }

    public float getYawDistance() {
        return yawDistance;
    }

    public float getPitchDistance() {
        return pitchDistance;
    }

    public float getPendingYawDelta() {
        return pendingYawDelta;
    }

    public float getPendingPitchDelta() {
        return pendingPitchDelta;
    }

    public boolean isMovementRandomized() {
        return randomizeMovement;
    }

    public void setRandomizeMovement(boolean randomizeMovement) {
        this.randomizeMovement = randomizeMovement;
    }

    public abstract boolean updateYaw();

    public abstract boolean updatePitch();

    public void capturePlayerRotation(LocalPlayer player) {
        savedYaw = player.getYRot();
        savedPitch = player.getXRot();
        savedPreviousYaw = player.yRotO;
        savedPreviousPitch = player.xRotO;
    }

    public void onPostRenderTick() {
    }

    public void onPreMouseUpdate() {
    }

    public void update(LocalPlayer player, boolean screenOpen) {
        if (player == null || screenOpen) {
            return;
        }
        boolean yawComplete = updateYaw();
        boolean pitchComplete = updatePitch();
        if (yawComplete && pitchComplete && Math.abs(pendingYawDelta) < 1.0f && Math.abs(pendingPitchDelta) < 1.0f) {
            complete = true;
        }
    }

    public boolean waitUntilComplete(long timeoutMillis) {
        int attempts = 0;
        while (!isComplete()) {
            try {
                Thread.sleep(10L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return true;
            }
            if (++attempts > timeoutMillis / 10L) {
                return true;
            }
        }
        return false;
    }

    protected float getMouseScale() {
        float sensitivityBase = RotationManager.INSTANCE.getMouseSensitivity() * 0.6f + 0.2f;
        return sensitivityBase * sensitivityBase * sensitivityBase * 8.0f;
    }

    protected boolean isOutsideTolerance(double absoluteError) {
        float rotationPerStep = getMouseScale() * 0.15f;
        return Math.round(absoluteError / rotationPerStep) > Math.max(Math.round(tolerance / rotationPerStep), 0L);
    }

    protected float addPendingStep(float pendingDelta, double error, double step) {
        return (float) (error > 0.0 ? pendingDelta + step : pendingDelta - step);
    }

    private void updateJitter() {
        ++jitterTicks;
        if (jitterTicks >= 250 + random.nextInt(50)) {
            jitterTicks = random.nextInt(50) - 100;
            yawJitterDirection = random.nextInt(3) - 1;
            pitchJitterDirection = -(random.nextInt(3) - 1);
        }
        int yawStep = yawJitterDirection;
        int pitchStep = pitchJitterDirection;
        if (random.nextInt(10) < 2) {
            yawStep = 0;
        }
        if (random.nextInt(10) < 2) {
            pitchStep = 0;
        }
        if (jitterTicks < 0) {
            yawStep = 0;
            pitchStep = 0;
        }
        if (random.nextInt(20) == 1) {
            yawJitter += yawStep;
            pitchJitter += pitchStep;
        }
        if ((pendingYawDelta > 0.0f && yawJitter < 0) || (pendingYawDelta < 0.0f && yawJitter > 0)) {
            yawJitter = 0;
        }
    }

    public void applyPendingMovement(boolean screenOpen) {
        if (randomizeMovement) {
            if (lastJitterTime == -1L) {
                lastJitterTime = System.currentTimeMillis();
            }
            long elapsedMillis = Math.min(System.currentTimeMillis() - lastJitterTime, 50L);
            lastJitterTime = System.currentTimeMillis();
            while (elapsedMillis-- > 0L) {
                updateJitter();
            }
            pendingYawDelta += yawJitter;
            pendingPitchDelta += pitchJitter;
        }
        int yawSteps = (int) pendingYawDelta;
        int pitchSteps = (int) pendingPitchDelta;
        float remainingYaw = pendingYawDelta - yawSteps;
        float remainingPitch = pendingPitchDelta - pitchSteps;
        if (Math.abs(yawSteps) == 0) {
            yawSteps = 0;
        }
        if (Math.abs(pitchSteps) == 0) {
            pitchSteps = 0;
        }
        float mouseScale = getMouseScale();
        float yawDelta = yawSteps * mouseScale;
        float pitchDelta = pitchSteps * mouseScale;
        if (!screenOpen) {
            applyMouseDelta(yawDelta, -pitchDelta);
        }
        yawDistance += Math.abs(yawDelta) * 0.15f;
        pitchDistance += Math.abs(pitchDelta) * 0.15f;
        pendingYawDelta = remainingYaw;
        pendingPitchDelta = remainingPitch;
        yawJitter = 0;
        pitchJitter = 0;
    }

    protected void applyMouseDelta(float yawDelta, float pitchDelta) {
        renderedYaw += yawDelta * 0.15f;
        renderedPitch = Math.max(-90.0f, Math.min(90.0f, renderedPitch - pitchDelta * 0.15f));
    }
}
