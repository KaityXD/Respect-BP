package kat.respect.b2.util;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * @deprecated Renamed to {@link ExplosionUtil} for shorter, cleaner naming.
 */
@Deprecated
public final class ExplosionUtils {
    private ExplosionUtils() {}

    public static float getSeenPercent(Vec3 explosionCenter, AABB targetBox, Entity raycastContext) {
        return ExplosionUtil.getSeenPercent(explosionCenter, targetBox, raycastContext);
    }
}
