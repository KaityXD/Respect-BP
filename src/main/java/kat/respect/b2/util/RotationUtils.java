package kat.respect.b2.util;

import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;

/**
 * Skidded from echo's RotationUtils, trimmed to the silent-rotation path
 * echo itself only uses for knockback displacement ("Only used for KB
 * displacement. Would remove otherwise" — forceSilentRotations). The rest
 * of echo's util (windmouse, GCD, claims, visibility sampling) is b2's
 * RotationHandler territory and not needed here.
 */
public final class RotationUtils {

    private static final Minecraft mc = Minecraft.getInstance();

    private static float[] lastRotations = new float[]{0f, 0f};
    private static float[] lastSentRotations = new float[]{0f, 0f};
    private static boolean isTracking = false;

    private RotationUtils() {}

    public static void initFromPlayer() {
        if (mc.player == null) return;
        lastRotations[0] = mc.player.getYRot();
        lastRotations[1] = mc.player.getXRot();
        lastSentRotations[0] = mc.player.getYRot();
        lastSentRotations[1] = mc.player.getXRot();
        ServerRotationHandler.updateServerRotations(mc.player.getYRot(), mc.player.getXRot());
    }

    public static void stopTracking() {
        if (mc.player != null) {
            ServerRotationHandler.syncToPlayer(mc.player.getYRot(), mc.player.getXRot());
            lastSentRotations[0] = mc.player.getYRot();
            lastSentRotations[1] = mc.player.getXRot();
        } else {
            ServerRotationHandler.reset();
        }
        isTracking = false;
    }

    public static float[] getLastRotations() {
        return lastRotations.clone();
    }

    public static void applySilentRotations(float[] rotations) {
        float yawDiff = Math.abs(Mth.wrapDegrees(rotations[0] - lastSentRotations[0]));
        float enforcedPitch = Mth.clamp(rotations[1], -90f, 90f);
        float pitchDiff = Math.abs(enforcedPitch - lastSentRotations[1]);

        if (yawDiff <= 0.01f && pitchDiff <= 0.01f) return;

        float normalizedYaw = lastSentRotations[0] + Mth.wrapDegrees(rotations[0] - lastSentRotations[0]);
        float normalizedPitch = Mth.clamp(enforcedPitch, -90f, 90f);

        ServerRotationHandler.setServerRotationsWithDelta(normalizedYaw, normalizedPitch);
        ServerRotationHandler.setHasSilentRotation(true);
        lastSentRotations[0] = normalizedYaw;
        lastSentRotations[1] = normalizedPitch;
    }

    /** Only used for KB displacement. Would remove otherwise. */
    public static void forceSilentRotations(float yaw, float pitch) {
        if (mc.player == null) return;

        float baseYaw = ServerRotationHandler.isHasSilentRotation() ? ServerRotationHandler.getServerYaw() : mc.player.getYRot();
        float basePitch = ServerRotationHandler.isHasSilentRotation() ? ServerRotationHandler.getServerPitch() : mc.player.getXRot();

        lastRotations[0] = baseYaw;
        lastRotations[1] = basePitch;
        lastSentRotations[0] = baseYaw;
        lastSentRotations[1] = basePitch;

        float[] targetRotations = ensureContinuity(
                new float[]{baseYaw, basePitch},
                new float[]{yaw, pitch}
        );

        applySilentRotations(targetRotations);
        lastRotations[0] = targetRotations[0];
        lastRotations[1] = targetRotations[1];
    }

    public static float[] ensureContinuity(float[] lastRot, float[] targetRot) {
        float lastYaw = Mth.wrapDegrees(lastRot[0]);
        float diff = Mth.wrapDegrees(targetRot[0] - lastYaw);
        return new float[]{lastYaw + diff, Mth.clamp(targetRot[1], -90f, 90f)};
    }

    public static float getSilentYaw() {
        return lastSentRotations[0];
    }

    public static float getSilentPitch() {
        return lastSentRotations[1];
    }

    public static boolean hasSilentRotation() {
        return ServerRotationHandler.isHasSilentRotation();
    }
}
