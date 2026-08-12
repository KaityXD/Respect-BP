package kat.respect.b2.mixin;

import kat.respect.b2.module.modules.combat.Hitbox;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Redirects Entity#getBoundingBox inside ProjectileUtil#getEntityHitResult so
 * the entity pick (crosshair raycast, weapon trace, simulation) sees Hitbox's
 * expanded box. Effortless port of Echo's MixinProjectileUtil — the 26.1.2
 * bytecode calls entity.getBoundingBox().inflate(getPickRadius()) per entity.
 */
@Mixin(ProjectileUtil.class)
public class HitboxMixin {

    private static final double PLAYER_STANDING_HITBOX_HEIGHT = 1.8;

    @Redirect(
            method = "getEntityHitResult",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getBoundingBox()Lnet/minecraft/world/phys/AABB;")
    )
    private static AABB respectB2$expandHitbox(Entity entity) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return entity.getBoundingBox().inflate(entity.getPickRadius());

        Hitbox hitbox = Hitbox.get();
        if (hitbox == null || !hitbox.isEnabled()) return entity.getBoundingBox().inflate(entity.getPickRadius());

        if (hitbox.isPlayersOnly() && !(entity instanceof Player)) {
            return entity.getBoundingBox().inflate(entity.getPickRadius());
        }
        if (!Hitbox.isTargetEligible(entity)) {
            return entity.getBoundingBox().inflate(entity.getPickRadius());
        }
        if (mc.player.distanceToSqr(entity) > Math.pow(hitbox.getRange(), 2)) {
            return entity.getBoundingBox().inflate(entity.getPickRadius());
        }

        AABB baseBox = entity.getBoundingBox();
        if (hitbox.isStaticHitbox() && entity instanceof Player player && player.isFallFlying()) {
            baseBox = new AABB(baseBox.minX, baseBox.minY, baseBox.minZ, baseBox.maxX,
                    baseBox.minY + PLAYER_STANDING_HITBOX_HEIGHT, baseBox.maxZ);
        }

        AABB originalBox = baseBox.inflate(entity.getPickRadius());
        if (hitbox.isUniform()) {
            double expandSize = hitbox.getExpandSize();
            return originalBox.inflate(expandSize, expandSize, expandSize);
        }
        return originalBox.inflate(hitbox.getExpandX(), hitbox.getExpandY(), hitbox.getExpandZ());
    }
}