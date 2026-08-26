package kat.respect.b2.module.modules.combat.crystaloptimizer;

import kat.respect.b2.module.ModuleManager;
import kat.respect.b2.module.mode.ModuleMode;
import kat.respect.b2.module.modules.combat.CrystalOptimizer;
import kat.respect.b2.module.setting.NumberSetting;
import kat.respect.b2.util.PacketUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.monster.MagmaCube;
import net.minecraft.world.entity.monster.Slime;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * Loop mode: instead of the state machine (crystal seen -> attack, no crystal ->
 * place), always run attack -> place and loop no matter what. Every cycle a
 * targetable crystal is broken and a fresh one is placed right after, so the
 * cycle repeats regardless of the current crystal/no-crystal state.
 */
public class LoopOptimizerMode implements ModuleMode {

    private static final Minecraft mc = Minecraft.getInstance();

    private final NumberSetting loopDelay;
    private int loopClock = 0;

    public LoopOptimizerMode(NumberSetting loopDelay) {
        this.loopDelay = loopDelay;
    }

    @Override
    public String getName() {
        return "Loop";
    }

    @Override
    public void onEnable(Object module) {
        loopClock = 0;
    }

    @Override
    public void onDisable(Object module) {
        loopClock = 0;
    }

    /** Runs from Crystal.doCrystalLogic so both Crystal and Dtap drive the loop. */
    public void tickLoop() {
        if (mc.player == null || mc.level == null || mc.screen != null) return;
        if (mc.player.isUsingItem()) return;

        if (loopClock > 0) {
            loopClock--;
            return;
        }

        HitResult target = mc.hitResult;
        if (target == null) return;

        BlockPos placePos = null;

        if (target instanceof EntityHitResult entityHit) {
            Entity entity = entityHit.getEntity();
            if (isBreakable(entity) && hasLineOfSight(entity)) {
                breakCrystal(entity);
            }
            placePos = BlockPos.containing(entity.getX(), entity.getY() - 1.0D, entity.getZ());
        } else if (target instanceof BlockHitResult blockHit && blockHit.getType() == HitResult.Type.BLOCK) {
            BlockPos pos = blockHit.getBlockPos();
            if (isValidBase(pos)) {
                Entity crystalOnBlock = getCrystalOnBlock(pos);
                if (crystalOnBlock != null && isLookingAtEntityHitbox(crystalOnBlock)) {
                    breakCrystal(crystalOnBlock);
                }
                placePos = pos;
            }
        }

        // Always place after the attack attempt — the loop continues no matter what.
        if (placePos != null && canPlaceCrystal(placePos)) {
            BlockHitResult placement = new BlockHitResult(Vec3.atCenterOf(placePos), Direction.UP, placePos, false);
            if (PacketUtils.placeBlock(placement)) {
                loopClock = loopDelay.getValue().intValue();
            }
        }
    }

    private void breakCrystal(Entity entity) {
        PacketUtils.attackEntity(entity);
        CrystalOptimizer optimizer = ModuleManager.INSTANCE.getModule(CrystalOptimizer.class);
        if (optimizer != null && optimizer.isEnabled()) {
            optimizer.optimizeBreak(entity);
        }
    }

    private boolean isBreakable(Entity entity) {
        return entity instanceof EndCrystal || entity instanceof Slime || entity instanceof MagmaCube;
    }

    private boolean isValidBase(BlockPos pos) {
        return mc.level.getBlockState(pos).is(Blocks.OBSIDIAN) || mc.level.getBlockState(pos).is(Blocks.BEDROCK);
    }

    private Entity getCrystalOnBlock(BlockPos pos) {
        if (mc.level == null) return null;
        BlockPos up = pos.above();
        List<Entity> entities = mc.level.getEntities(
                null,
                new AABB(up.getX(), up.getY(), up.getZ(), up.getX() + 1.0, up.getY() + 2.0, up.getZ() + 1.0)
        );
        for (Entity e : entities) {
            if (isBreakable(e) && e.isAlive()) {
                return e;
            }
        }
        return null;
    }

    private boolean canPlaceCrystal(BlockPos pos) {
        if (mc.level == null) return false;
        BlockPos up = pos.above();
        if (!mc.level.getBlockState(up).isAir()) return false;
        List<Entity> list = mc.level.getEntities(
                null,
                new AABB(up.getX(), up.getY(), up.getZ(), up.getX() + 1.0, up.getY() + 2.0, up.getZ() + 1.0)
        );
        return list.isEmpty();
    }

    private boolean isLookingAtEntityHitbox(Entity entity) {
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

    private boolean hasLineOfSight(Entity entity) {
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
