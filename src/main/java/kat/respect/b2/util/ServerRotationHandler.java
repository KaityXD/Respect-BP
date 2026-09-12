package kat.respect.b2.util;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

public final class ServerRotationHandler {

    private static float serverYaw = 0f;
    private static float serverPitch = 0f;
    private static float prevServerYaw = 0f;
    private static float prevServerPitch = 0f;
    private static float serverDeltaYaw = 0f;
    private static boolean hasSilentRotation = false;

    private ServerRotationHandler() {}

    public static float getServerYaw() {
        return serverYaw;
    }

    public static void setServerYaw(float serverYaw) {
        ServerRotationHandler.serverYaw = serverYaw;
    }

    public static float getServerPitch() {
        return serverPitch;
    }

    public static void setServerPitch(float serverPitch) {
        ServerRotationHandler.serverPitch = serverPitch;
    }

    public static float getPrevServerYaw() {
        return prevServerYaw;
    }

    public static float getPrevServerPitch() {
        return prevServerPitch;
    }

    public static float getServerDeltaYaw() {
        return serverDeltaYaw;
    }

    public static void setServerDeltaYaw(float serverDeltaYaw) {
        ServerRotationHandler.serverDeltaYaw = serverDeltaYaw;
    }

    public static boolean isHasSilentRotation() {
        return hasSilentRotation;
    }

    public static void setHasSilentRotation(boolean hasSilentRotation) {
        ServerRotationHandler.hasSilentRotation = hasSilentRotation;
    }

    public static void updateServerRotations(float yaw, float pitch) {

        prevServerYaw = serverYaw;
        prevServerPitch = serverPitch;

        serverYaw = serverYaw + Mth.wrapDegrees(yaw - serverYaw);
        float enforcedPitch = Mth.clamp(pitch, -90f, 90f);
        serverPitch = Mth.clamp(enforcedPitch, -90f, 90f);
        serverDeltaYaw = 0f;
    }

    public static void setServerRotationsWithDelta(float yaw, float pitch) {

        prevServerYaw = serverYaw;
        prevServerPitch = serverPitch;

        float wrappedDelta = Mth.wrapDegrees(yaw - serverYaw);
        serverDeltaYaw = wrappedDelta;
        serverYaw = yaw;
        float enforcedPitch = Mth.clamp(pitch, -90f, 90f);
        serverPitch = Mth.clamp(enforcedPitch, -90f, 90f);
    }

    public static void reset() {
        serverDeltaYaw = 0f;
        hasSilentRotation = false;
    }

    public static void syncToPlayer(float playerYaw, float playerPitch) {

        prevServerYaw = serverYaw;
        prevServerPitch = serverPitch;

        serverYaw = serverYaw + Mth.wrapDegrees(playerYaw - serverYaw);
        float enforcedPitch = Mth.clamp(playerPitch, -90f, 90f);
        serverPitch = Mth.clamp(enforcedPitch, -90f, 90f);
        serverDeltaYaw = 0f;
        hasSilentRotation = false;
    }

    public static Vec3 getRotationVector(float pitch, float yaw) {
        float pitchRad = pitch * Mth.DEG_TO_RAD;
        float yawRad = -yaw * Mth.DEG_TO_RAD;
        float cosPitch = Mth.cos(pitchRad);
        float sinPitch = Mth.sin(pitchRad);
        float cosYaw = Mth.cos(yawRad);
        float sinYaw = Mth.sin(yawRad);
        return new Vec3(sinYaw * cosPitch, -sinPitch, cosYaw * cosPitch);
    }
}
