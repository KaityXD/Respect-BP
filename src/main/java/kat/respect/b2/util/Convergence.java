package kat.respect.b2.util;

import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;

public class Convergence {

    private static final Minecraft mc = Minecraft.getInstance();

    private float prevPlayerYaw;
    private float prevPlayerPitch;
    private float prevServerYaw;
    private float prevServerPitch;

    private float lastDeltaPlayerYaw;
    private float lastDeltaPlayerPitch;
    private float lastDeltaServerYaw;
    private float lastDeltaServerPitch;

    private float lastInteractionPitchDelta;
    private boolean primed;
    private boolean hasInteractionPitchDelta;

    public void reset() {
        primed = false;
        hasInteractionPitchDelta = false;
    }

    public void update() {
        if (mc.player == null) {
            primed = false;
            return;
        }

        float curPlayerYaw = mc.player.getYRot();
        float curPlayerPitch = mc.player.getXRot();
        float curServerYaw = RotationHandler.getSilentYaw();
        float curServerPitch = RotationHandler.getSilentPitch();

        if (primed) {
            lastDeltaPlayerYaw = Math.abs(Mth.wrapDegrees(curPlayerYaw - prevPlayerYaw));
            lastDeltaPlayerPitch = Math.abs(curPlayerPitch - prevPlayerPitch);
            lastDeltaServerYaw = Math.abs(Mth.wrapDegrees(curServerYaw - prevServerYaw));
            lastDeltaServerPitch = Math.abs(curServerPitch - prevServerPitch);
        } else {
            lastDeltaPlayerYaw = lastDeltaPlayerPitch = Float.MAX_VALUE;
            lastDeltaServerYaw = lastDeltaServerPitch = Float.MAX_VALUE;
        }

        prevPlayerYaw = curPlayerYaw;
        prevPlayerPitch = curPlayerPitch;
        prevServerYaw = curServerYaw;
        prevServerPitch = curServerPitch;
        primed = true;
    }

    public boolean isSettled(float threshold) {
        if (!primed) return false;
        boolean silent = RotationHandler.isSilentActive();
        float deltaYaw = silent ? lastDeltaServerYaw : lastDeltaPlayerYaw;
        float deltaPitch = silent ? lastDeltaServerPitch : lastDeltaPlayerPitch;
        return deltaYaw < threshold && deltaPitch < threshold;
    }

    public boolean isPlaceSafe(float threshold) {
        if (!primed) return false;
        float deltaPitch = pitchDelta();
        if (deltaPitch < threshold) return true;
        return !hasInteractionPitchDelta || Math.abs(deltaPitch - lastInteractionPitchDelta) >= 0.001f;
    }

    public boolean isDuplicateRotPlaceSafe(float threshold) {
        return isPlaceSafe(threshold);
    }

    public void markInteract() {
        if (!primed) return;
        lastInteractionPitchDelta = pitchDelta();
        hasInteractionPitchDelta = true;
    }

    public void markInteraction() {
        markInteract();
    }

    public float pitchDelta() {
        return RotationHandler.isSilentActive() ? lastDeltaServerPitch : lastDeltaPlayerPitch;
    }
}
