package kat.respect.b2.bridge;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;

/**
 * Framework hook for the remote Hitbox module's entity-pick expansion.
 * The full expand decision lives here so the mixin never touches the
 * module class.
 */
public final class HitboxBridge {

    public interface Hook {
        boolean isEnabled();

        boolean isPlayersOnly();

        boolean isTargetEligible(Entity entity);

        double getRange();

        boolean isStaticHitbox();

        boolean isUniform();

        double getExpandSize();

        double getExpandX();

        double getExpandY();

        double getExpandZ();
    }

    private static final double PLAYER_STANDING_HITBOX_HEIGHT = 1.8;

    private static Hook hook;

    public static void register(Hook h) {
        hook = h;
    }

    public static AABB expand(Entity entity) {
        AABB vanilla = entity.getBoundingBox().inflate(entity.getPickRadius());
        if (hook == null || !hook.isEnabled()) return vanilla;

        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return vanilla;

        if (hook.isPlayersOnly() && !(entity instanceof Player)) return vanilla;
        if (!hook.isTargetEligible(entity)) return vanilla;
        if (mc.player.distanceToSqr(entity) > Math.pow(hook.getRange(), 2)) return vanilla;

        AABB baseBox = entity.getBoundingBox();
        if (hook.isStaticHitbox() && entity instanceof Player player && player.isFallFlying()) {
            baseBox = new AABB(baseBox.minX, baseBox.minY, baseBox.minZ, baseBox.maxX,
                    baseBox.minY + PLAYER_STANDING_HITBOX_HEIGHT, baseBox.maxZ);
        }

        AABB originalBox = baseBox.inflate(entity.getPickRadius());
        if (hook.isUniform()) {
            double expandSize = hook.getExpandSize();
            return originalBox.inflate(expandSize, expandSize, expandSize);
        }
        return originalBox.inflate(hook.getExpandX(), hook.getExpandY(), hook.getExpandZ());
    }

    private HitboxBridge() {
    }
}
