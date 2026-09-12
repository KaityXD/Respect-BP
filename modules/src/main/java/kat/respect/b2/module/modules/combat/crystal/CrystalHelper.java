package kat.respect.b2.module.modules.combat.crystal;

import kat.respect.b2.util.PacketUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.monster.MagmaCube;
import net.minecraft.world.entity.monster.Slime;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;

public final class CrystalHelper {

    private static final Minecraft mc = Minecraft.getInstance();

    private CrystalHelper() {}

    public static Entity getCrystalOnBlock(BlockPos pos) {
        if (mc.level == null) return null;
        BlockPos up = pos.above();
        List<Entity> entities = mc.level.getEntities(
                null,
                new AABB(
                        up.getX(),
                        up.getY(),
                        up.getZ(),
                        up.getX() + 1.0,
                        up.getY() + 2.0,
                        up.getZ() + 1.0
                )
        );
        for (Entity e : entities) {
            if ((e instanceof EndCrystal || e instanceof Slime || e instanceof MagmaCube) && e.isAlive()) {
                return e;
            }
        }
        return null;
    }

    public static boolean isLookingAtEntityHitbox(Entity entity) {
        if (mc.player == null || mc.level == null || entity == null) return false;
        Vec3 eyePos = mc.player.getEyePosition();
        Vec3 lookVec = mc.player.getViewVector(1.0F);
        Vec3 reachVec = eyePos.add(lookVec.scale(4.5));
        AABB box = entity.getBoundingBox();
        java.util.Optional<Vec3> clip = box.clip(eyePos, reachVec);
        if (clip.isEmpty()) return false;

        Vec3 hitVec = clip.get();

        BlockHitResult blockHit = mc.level.clip(new ClipContext(
                eyePos,
                hitVec,
                ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,
                mc.player
        ));

        if (blockHit.getType() != HitResult.Type.MISS) {
            if (blockHit.getLocation().distanceToSqr(eyePos) < hitVec.distanceToSqr(eyePos) - 0.01) {
                return false;
            }
        }

        return true;
    }

    public static boolean hasLineOfSight(Entity entity) {
        if (mc.player == null || mc.level == null || entity == null) return false;

        Vec3 eyePos = mc.player.getEyePosition();
        Vec3 entityCenter = entity.getBoundingBox().getCenter();
        Vec3 entityTop = new Vec3(entityCenter.x, entity.getBoundingBox().maxY - 0.1, entityCenter.z);
        Vec3 entityBottom = new Vec3(entityCenter.x, entity.getBoundingBox().minY + 0.1, entityCenter.z);

        return isPointVisible(eyePos, entityCenter) || isPointVisible(eyePos, entityTop) || isPointVisible(eyePos, entityBottom);
    }

    public static boolean isPointVisible(Vec3 eyePos, Vec3 targetPos) {
        BlockHitResult result = mc.level.clip(new ClipContext(
                eyePos,
                targetPos,
                ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE,
                mc.player
        ));
        return result.getType() == HitResult.Type.MISS || result.getLocation().distanceToSqr(eyePos) >= targetPos.distanceToSqr(eyePos) - 0.05;
    }

    public static boolean canPlaceCrystal(BlockPos pos) {
        if (mc.level == null) return false;
        BlockPos up = pos.above();
        if (!mc.level.getBlockState(up).isAir()) return false;
        List<Entity> list = mc.level.getEntities(
                null,
                new AABB(
                        up.getX(),
                        up.getY(),
                        up.getZ(),
                        up.getX() + 1.0,
                        up.getY() + 2.0,
                        up.getZ() + 1.0
                )
        );
        return list.isEmpty();
    }

    public static boolean isDeadBodyNearby() {
        if (mc.level == null || mc.player == null) return false;
        return mc.level
                .players()
                .parallelStream()
                .filter(e -> e != mc.player)
                .filter(e -> e.distanceToSqr(mc.player) <= 36)
                .anyMatch(LivingEntity::isDeadOrDying);
    }

    public static boolean cantBreakCrystal() {
        if (mc.player == null) return false;
        MobEffectInstance weakness = mc.player.getEffect(MobEffects.WEAKNESS);
        MobEffectInstance strength = mc.player.getEffect(MobEffects.STRENGTH);
        return !(
                weakness == null ||
                        (strength != null && strength.getAmplifier() > weakness.getAmplifier()) ||
                        isTool(mc.player.getMainHandItem())
        );
    }

    public static boolean isTool(ItemStack stack) {
        if (stack.isEmpty()) return false;
        return (
                stack.is(ItemTags.SWORDS) ||
                        stack.is(ItemTags.AXES) ||
                        stack.is(ItemTags.PICKAXES) ||
                        stack.is(ItemTags.SHOVELS) ||
                        stack.is(ItemTags.HOES)
        );
    }

    public static boolean damageTickCheck() {
        if (mc.level == null || mc.player == null) return false;
        return mc.level
                .players()
                .parallelStream()
                .filter(e -> e != mc.player)
                .filter(e -> e.distanceToSqr(mc.player) < 36)
                .filter(e -> e.getLastHurtByMob() == null)
                .filter(e -> !e.onGround())
                .anyMatch(e -> e.hurtTime >= 2);
    }

    public static void selectSword() {
        if (mc.player == null) return;
        for (int i = 0; i < 9; i++) {
            if (mc.player.getInventory().getItem(i).is(ItemTags.SWORDS)) {
                PacketUtils.setSelectedSlot(i);
                return;
            }
        }
    }

    public static int getPingTicks() {
        if (mc.getConnection() == null || mc.player == null) return 1;
        PlayerInfo info = mc.getConnection().getPlayerInfo(mc.player.getUUID());
        if (info == null) return 1;
        return Math.max(1, (info.getLatency() + 49) / 50);
    }
}
