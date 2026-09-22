package kat.respect.b2.rotation;

import net.minecraft.util.Mth;

public class RotAngles {
    protected final float yaw;
    protected final float pitch;

    public RotAngles(float yaw, float pitch) {
        this.yaw = yaw;
        this.pitch = pitch;
    }

    public RotAngles(double yaw, double pitch) {
        this((float) yaw, (float) pitch);
    }

    public float yaw() { return yaw; }
    public float pitch() { return pitch; }
    public float getYaw() { return yaw; }
    public float getPitch() { return pitch; }

    public RotAngles add(RotAngles other) {
        return new RotAngles(yaw + other.yaw, pitch + other.pitch);
    }

    public RotAngles sub(RotAngles other) {
        return new RotAngles(yaw - other.yaw, pitch - other.pitch);
    }

    public RotAngles subtract(RotAngles other) {
        return sub(other);
    }

    public RotAngles norm() {
        return new RotAngles(Mth.wrapDegrees(yaw), pitch);
    }

    public RotAngles normalizeYaw() {
        return norm();
    }

    public double mag() {
        return Math.abs(yaw) + Math.abs(pitch);
    }

    public double magnitude() {
        return mag();
    }

    public boolean sameYaw(RotAngles other) {
        float diff = Math.abs(Mth.wrapDegrees(yaw) - Mth.wrapDegrees(other.yaw));
        return diff < 0.1f || diff > 359.9f;
    }

    public boolean hasSameYaw(RotAngles other) {
        return sameYaw(other);
    }

    public boolean approx(RotAngles other) {
        return sameYaw(other) && Math.abs(pitch - other.pitch) < 0.1f;
    }

    public boolean approximatelyEquals(RotAngles other) {
        return approx(other);
    }

    public boolean within(RotAngles other, float tol) {
        float yawDiff = Math.abs(Mth.wrapDegrees(yaw) - Mth.wrapDegrees(other.yaw));
        float pitchDiff = Math.abs(pitch - other.pitch);
        return (yawDiff < tol || yawDiff > 360.0f - tol) && pitchDiff < tol;
    }

    public boolean isWithin(RotAngles other, float tolerance) {
        return within(other, tolerance);
    }
}
