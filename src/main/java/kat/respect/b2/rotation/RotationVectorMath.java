package kat.respect.b2.rotation;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * Port of Vape's RotationVectorMath: eye->target angle math with yaw
 * continuity, plus mouse-grid quantization so every rotation step is an
 * exact integer multiple of the sensitivity's mouse pixel.
 */
public final class RotationVectorMath {
    public static final double DEGREES_TO_RADIANS = Math.PI / 180.0;
    public static final double RADIANS_TO_DEGREES = 180.0 / Math.PI;

    private RotationVectorMath() {
    }

    public static Vec3 getLookVector(RotationAngles rotation) {
        float f = Mth.cos(-rotation.getYaw() * (float) DEGREES_TO_RADIANS - (float) Math.PI);
        float f2 = Mth.sin(-rotation.getYaw() * (float) DEGREES_TO_RADIANS - (float) Math.PI);
        float f3 = -Mth.cos(-rotation.getPitch() * (float) DEGREES_TO_RADIANS);
        float f4 = Mth.sin(-rotation.getPitch() * (float) DEGREES_TO_RADIANS);
        return new Vec3(f2 * f3, f4, f * f3);
    }

    /**
     * Rotation from the eye position to a target point. When normalizeYaw is
     * set and the target sits more than 90 degrees behind the current yaw, the
     * pitch is clamped so the player never looks back over their shoulder.
     */
    public static RotationAngles calculateRotation(Vec3 eye, Vec3 target, float currentYaw, boolean normalizeYaw) {
        double d0 = eye.x - target.x;
        double d1 = eye.y - target.y;
        double d2 = eye.z - target.z;
        double yaw = Math.atan2(d0, -d2) * RADIANS_TO_DEGREES;
        double horizontalDistance = Math.sqrt(d0 * d0 + d2 * d2);
        double pitch = Math.atan2(d1, horizontalDistance) * RADIANS_TO_DEGREES;
        double yawDifference = (int) ((yaw - currentYaw) % 360.0);
        yawDifference = Math.abs(Mth.wrapDegrees((float) yawDifference));
        if (normalizeYaw && yawDifference > 90.0) {
            pitch = 90.0;
        }
        return new RotationAngles((float) yaw, (float) pitch);
    }

    /** Wrapped yaw delta between two rotations. */
    public static RotationAngles subtract(RotationAngles from, RotationAngles to) {
        float yawDelta = Mth.wrapDegrees(to.getYaw()) - Mth.wrapDegrees(from.getYaw());
        if (yawDelta <= -180.0f) {
            yawDelta += 360.0f;
        } else if (yawDelta > 180.0f) {
            yawDelta -= 360.0f;
        }
        return new RotationAngles(yawDelta, to.getPitch() - from.getPitch());
    }

    /**
     * Snaps the desired target rotation onto the mouse-pixel grid of the
     * current sensitivity. The returned yaw/pitch differ from the current
     * rotation by an exact integer number of pixels, so the resulting packet
     * deltas are always reachable by real mouse input.
     */
    public static RotationAngles getFixedRotation(Vec3 eye, Vec3 target, float currentYaw, float currentPitch) {
        double dx = eye.x - target.x;
        double dy = eye.y - target.y;
        double dz = eye.z - target.z;
        double rawYaw = Math.atan2(dx, -dz) * RADIANS_TO_DEGREES;
        double horizontalDistance = Math.sqrt(dx * dx + dz * dz);
        double rawPitch = Math.atan2(dy, horizontalDistance) * RADIANS_TO_DEGREES;
        float sensitivity = RotationManager.INSTANCE.getMouseSensitivity();
        float sensitivityBase = sensitivity * 0.6f + 0.2f;
        float degreesPerPixel = sensitivityBase * sensitivityBase * sensitivityBase * 8.0f * 0.15f;
        float yawError = Mth.wrapDegrees((float) (rawYaw - currentYaw));
        int yawPixels = Math.round(yawError / degreesPerPixel);
        float pitchError = Mth.wrapDegrees((float) (rawPitch - currentPitch));
        int pitchPixels = Math.round(pitchError / degreesPerPixel);
        return new RotationAngles(
                currentYaw + degreesPerPixel * yawPixels,
                Mth.clamp(currentPitch + degreesPerPixel * pitchPixels, -90.0f, 90.0f)
        );
    }
}