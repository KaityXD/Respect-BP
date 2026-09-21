package kat.respect.b2.util;

import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class ProjectionUtil {

    private static final Minecraft mc = Minecraft.getInstance();

    private ProjectionUtil() {}

    public static float[] worldToScreen(double x, double y, double z) {
        if (mc.gameRenderer == null || mc.getWindow() == null) return null;

        var camera = mc.gameRenderer.getMainCamera();
        Vec3 cam = camera.position();
        float yaw = camera.yRot();
        float pitch = camera.xRot();

        double dx = x - cam.x;
        double dy = y - cam.y;
        double dz = z - cam.z;

        float yawRad = yaw * Mth.DEG_TO_RAD;
        float pitchRad = pitch * Mth.DEG_TO_RAD;
        float cosYaw = Mth.cos(yawRad);
        float sinYaw = Mth.sin(yawRad);
        float cosPitch = Mth.cos(pitchRad);
        float sinPitch = Mth.sin(pitchRad);

        double fx = -sinYaw * cosPitch;
        double fy = -sinPitch;
        double fz = cosYaw * cosPitch;

        double rx = -cosYaw;
        double rz = -sinYaw;

        double ux = -rz * fy;
        double uy = rz * fx - rx * fz;
        double uz = rx * fy;

        double depth = dx * fx + dy * fy + dz * fz;
        if (depth <= 0.05) return null;

        double cx = dx * rx + dz * rz;
        double cy = dx * ux + dy * uy + dz * uz;

        float fov = camera.getFov();
        if (fov <= 0.0f) {
            fov = mc.options.fov().get().floatValue();
        }
        double screenW = mc.getWindow().getGuiScaledWidth();
        double screenH = mc.getWindow().getGuiScaledHeight();
        double focal = (screenH * 0.5) / Math.tan(Math.toRadians(fov) * 0.5);

        return new float[]{
                (float) (screenW * 0.5 + cx / depth * focal),
                (float) (screenH * 0.5 - cy / depth * focal),
                (float) depth
        };
    }

    public static float[] projectBox(AABB box) {
        float minX = Float.MAX_VALUE;
        float minY = Float.MAX_VALUE;
        float maxX = -Float.MAX_VALUE;
        float maxY = -Float.MAX_VALUE;

        for (int corner = 0; corner < 8; corner++) {
            double x = (corner & 1) == 0 ? box.minX : box.maxX;
            double y = (corner & 2) == 0 ? box.minY : box.maxY;
            double z = (corner & 4) == 0 ? box.minZ : box.maxZ;

            float[] point = worldToScreen(x, y, z);
            if (point == null) return null;

            if (point[0] < minX) minX = point[0];
            if (point[0] > maxX) maxX = point[0];
            if (point[1] < minY) minY = point[1];
            if (point[1] > maxY) maxY = point[1];
        }

        return new float[]{minX, minY, maxX, maxY};
    }

    public static AABB interpolatedBox(Entity entity, float partialTick) {
        double x = Mth.lerp(partialTick, entity.xo, entity.getX());
        double y = Mth.lerp(partialTick, entity.yo, entity.getY());
        double z = Mth.lerp(partialTick, entity.zo, entity.getZ());
        return entity.getBoundingBox().move(x - entity.getX(), y - entity.getY(), z - entity.getZ());
    }

    public static Vec3 interpolatedPosition(Entity entity, float partialTick) {
        return new Vec3(
                Mth.lerp(partialTick, entity.xo, entity.getX()),
                Mth.lerp(partialTick, entity.yo, entity.getY()),
                Mth.lerp(partialTick, entity.zo, entity.getZ())
        );
    }

    public static float partialTick() {
        return mc.getDeltaTracker() != null ? mc.getDeltaTracker().getGameTimeDeltaPartialTick(false) : 0.0f;
    }
}
