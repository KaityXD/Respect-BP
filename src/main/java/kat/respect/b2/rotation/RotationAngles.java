package kat.respect.b2.rotation;

import net.minecraft.util.Mth;

public class RotationAngles {
    private final float yaw;
    private final float pitch;

    public RotationAngles(float yaw, float pitch) {
        this.yaw = yaw;
        this.pitch = pitch;
    }

    public RotationAngles(double yaw, double pitch) {
        this((float) yaw, (float) pitch);
    }

    public float getYaw() {
        return yaw;
    }

    public float getPitch() {
        return pitch;
    }

    public RotationAngles add(RotationAngles other) {
        return new RotationAngles(yaw + other.yaw, pitch + other.pitch);
    }

    public RotationAngles subtract(RotationAngles other) {
        return new RotationAngles(yaw - other.yaw, pitch - other.pitch);
    }

    public RotationAngles normalizeYaw() {
        return new RotationAngles(Mth.wrapDegrees(yaw), pitch);
    }

    public double magnitude() {
        return Math.abs(yaw) + Math.abs(pitch);
    }

    public boolean hasSameYaw(RotationAngles other) {
        float difference = Math.abs(Mth.wrapDegrees(yaw) - Mth.wrapDegrees(other.yaw));
        return difference < 0.1f || difference > 359.9f;
    }

    public boolean approximatelyEquals(RotationAngles other) {
        return hasSameYaw(other) && Math.abs(pitch - other.pitch) < 0.1f;
    }

    public boolean isWithin(RotationAngles other, float tolerance) {
        float yawDifference = Math.abs(Mth.wrapDegrees(yaw) - Mth.wrapDegrees(other.yaw));
        float pitchDifference = Math.abs(pitch - other.pitch);
        return (yawDifference < tolerance || yawDifference > 360.0f - tolerance) && pitchDifference < tolerance;
    }
}
