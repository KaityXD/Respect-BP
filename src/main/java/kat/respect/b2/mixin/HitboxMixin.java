package kat.respect.b2.mixin;

import kat.respect.b2.bridge.HitboxBridge;
import net.minecraft.world.entity.Entity;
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

    @Redirect(
            method = "getEntityHitResult",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getBoundingBox()Lnet/minecraft/world/phys/AABB;")
    )
    private static AABB respectB2$expandHitbox(Entity entity) {
        return HitboxBridge.expand(entity);
    }
}