package kat.respect.b2.module.modules.combat.crystaloptimizer;

import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.game.ServerboundAttackPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.monster.MagmaCube;
import net.minecraft.world.entity.monster.Slime;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import kat.respect.b2.event.events.PacketEvent;
import kat.respect.b2.module.mode.ModuleMode;

public class RespectOptimizerMode implements ModuleMode {

    private static final Minecraft mc = Minecraft.getInstance();

    @Override
    public String getName() {
        return "Respect";
    }

    @Override
    public void onPacket(PacketEvent event, Object module) {
        if (!event.isSend() || mc.player == null || mc.level == null) return;

        int targetId = -1;
        if (event.getPacket() instanceof ServerboundAttackPacket attackPacket) {
            targetId = attackPacket.entityId();
        } else if (event.getPacket() instanceof ServerboundInteractPacket interactPacket) {
            if (interactPacket.hand() == null) {
                targetId = interactPacket.entityId();
            }
        }

        if (targetId != -1) {
            Entity target = null;
            if (mc.hitResult instanceof EntityHitResult hit && mc.hitResult.getType() == HitResult.Type.ENTITY) {
                target = hit.getEntity();
            }

            if (target == null) {
                target = mc.level.getEntity(targetId);
            }

            if (target instanceof EndCrystal || target instanceof Slime || target instanceof MagmaCube) {
                if (!canBreakCrystal()) return;

                target.discard();
                target.setRemoved(Entity.RemovalReason.KILLED);
            }
        }
    }

    public boolean canBreakCrystal() {
        if (mc.player == null) return false;
        MobEffectInstance weakness = mc.player.getEffect(MobEffects.WEAKNESS);
        MobEffectInstance strength = mc.player.getEffect(MobEffects.STRENGTH);
        return (weakness == null
                || (strength != null && strength.getAmplifier() > weakness.getAmplifier())
                || isTool(mc.player.getMainHandItem()));
    }

    public boolean isTool(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        return (stack.is(ItemTags.SWORDS)
                || stack.is(ItemTags.AXES)
                || stack.is(ItemTags.PICKAXES)
                || stack.is(ItemTags.SHOVELS)
                || stack.is(ItemTags.HOES));
    }

    public boolean hasLineOfSight(Entity entity) {
        if (mc.player == null || mc.level == null || entity == null) return false;

        Vec3 eyePos = mc.player.getEyePosition();
        Vec3 entityCenter = entity.getBoundingBox().getCenter();
        Vec3 entityTop = new Vec3(entityCenter.x, entity.getBoundingBox().maxY - 0.1, entityCenter.z);
        Vec3 entityBottom = new Vec3(entityCenter.x, entity.getBoundingBox().minY + 0.1, entityCenter.z);

        return isPointVisible(eyePos, entityCenter) || isPointVisible(eyePos, entityTop) || isPointVisible(eyePos, entityBottom);
    }

    private boolean isPointVisible(Vec3 eyePos, Vec3 targetPos) {
        BlockHitResult result = mc.level.clip(new ClipContext(
            eyePos,
            targetPos,
            ClipContext.Block.COLLIDER,
            ClipContext.Fluid.NONE,
            mc.player
        ));
        return result.getType() == HitResult.Type.MISS || result.getLocation().distanceToSqr(eyePos) >= targetPos.distanceToSqr(eyePos) - 0.05;
    }
}
