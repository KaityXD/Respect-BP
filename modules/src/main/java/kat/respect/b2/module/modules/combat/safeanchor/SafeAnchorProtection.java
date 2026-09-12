package kat.respect.b2.module.modules.combat.safeanchor;

import kat.respect.b2.module.modules.combat.SafeAnchor;
import kat.respect.b2.util.PacketUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;

public final class SafeAnchorProtection {

    private static final Minecraft mc = Minecraft.getInstance();

    private SafeAnchorProtection() {}

    public static Vec3 getFaceCenter(BlockPos pos, Direction side) {
        return Vec3.atCenterOf(pos).add(
                side.getStepX() * 0.5,
                side.getStepY() * 0.5,
                side.getStepZ() * 0.5
        );
    }

    public static BlockHitResult getBestBlockHitResult(BlockPos pos) {
        if (mc.player == null || mc.level == null || pos == null) return null;

        Vec3 eyePos = mc.player.getEyePosition();
        Vec3 blockCenter = Vec3.atCenterOf(pos);

        BlockHitResult centerClip = mc.level.clip(new ClipContext(
                eyePos, blockCenter, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));

        if (centerClip != null && centerClip.getType() == HitResult.Type.BLOCK && centerClip.getBlockPos().equals(pos)) {
            Direction dir = centerClip.getDirection();
            Vec3 normal = new Vec3(dir.getStepX(), dir.getStepY(), dir.getStepZ());
            if (eyePos.subtract(centerClip.getLocation()).dot(normal) > 0) return centerClip;
        }

        double bestDist = Double.MAX_VALUE;
        BlockHitResult bestClip = null;

        for (Direction side : Direction.values()) {
            Vec3 faceCenter = getFaceCenter(pos, side);
            Vec3 normal = new Vec3(side.getStepX(), side.getStepY(), side.getStepZ());
            if (eyePos.subtract(faceCenter).dot(normal) <= 0) continue;

            BlockHitResult faceClip = mc.level.clip(new ClipContext(
                    eyePos, faceCenter, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));

            if (faceClip != null && faceClip.getType() == HitResult.Type.BLOCK && faceClip.getBlockPos().equals(pos)) {
                double dist = eyePos.distanceToSqr(faceClip.getLocation());
                if (dist < bestDist) { bestDist = dist; bestClip = faceClip; }
            }
        }

        if (bestClip != null) return bestClip;

        Direction bestSide = null;
        double minCenterDist = Double.MAX_VALUE;

        for (Direction side : Direction.values()) {
            Vec3 faceCenter = getFaceCenter(pos, side);
            Vec3 normal = new Vec3(side.getStepX(), side.getStepY(), side.getStepZ());
            if (eyePos.subtract(faceCenter).dot(normal) <= 0) continue;

            double dist = eyePos.distanceToSqr(faceCenter);
            if (dist < minCenterDist) { minCenterDist = dist; bestSide = side; }
        }

        if (bestSide == null) bestSide = Direction.UP;

        return new BlockHitResult(getFaceCenter(pos, bestSide), bestSide, pos, false);
    }

    public static BlockHitResult findPlacementSide(BlockPos pos, BlockPos targetAnchorPos) {
        if (mc.player == null || mc.level == null) return null;

        Vec3 eyePos = mc.player.getEyePosition();
        Vec3 lookVec = pos.getCenter().subtract(eyePos);
        double bestRelevancy = -Double.MAX_VALUE;
        Direction bestSide = null;
        BlockPos bestNeighbor = null;

        for (Direction side : Direction.values()) {
            BlockPos neighbor = pos.relative(side);
            if (targetAnchorPos != null && neighbor.equals(targetAnchorPos)) continue;
            if (isReplaceable(neighbor)) continue;

            Direction placeFace = side.getOpposite();
            Vec3 faceCenter = getFaceCenter(neighbor, placeFace);
            Vec3 normal = new Vec3(placeFace.getStepX(), placeFace.getStepY(), placeFace.getStepZ());
            if (eyePos.subtract(faceCenter).dot(normal) <= 0) continue;

            double relevancy = side.getAxis().choose(lookVec.x(), lookVec.y(), lookVec.z()) * side.getAxisDirection().getStep();
            if (relevancy > bestRelevancy) {
                bestRelevancy = relevancy;
                bestSide = side;
                bestNeighbor = neighbor;
            }
        }

        if (bestSide != null && bestNeighbor != null) {
            Direction placeFace = bestSide.getOpposite();
            Vec3 faceCenter = getFaceCenter(bestNeighbor, placeFace);

            BlockHitResult clipResult = mc.level.clip(new ClipContext(
                    eyePos, faceCenter, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));

            if (clipResult != null && clipResult.getType() == HitResult.Type.BLOCK && clipResult.getBlockPos().equals(bestNeighbor)) {
                return clipResult;
            }

            return new BlockHitResult(faceCenter, placeFace, bestNeighbor, false);
        }

        return null;
    }

    public static boolean isValidShieldPos(BlockPos pos, BlockPos targetAnchorPos, double maxRange) {
        if (pos == null || mc.player == null) return false;
        if (!isReplaceable(pos)) return false;
        if (targetAnchorPos != null && pos.equals(targetAnchorPos)) return false;
        BlockPos playerPos = mc.player.blockPosition();
        if (pos.equals(playerPos) || pos.equals(playerPos.above())) return false;
        if (mc.player.getEyePosition().distanceTo(Vec3.atCenterOf(pos)) > maxRange) return false;
        return findPlacementSide(pos, targetAnchorPos) != null;
    }

    public static BlockPos computeProtectionPos(BlockPos targetAnchorPos, double maxRange) {
        if (mc.player == null || targetAnchorPos == null) {
            return null;
        }

        double distSq = mc.player.getEyePosition().distanceToSqr(Vec3.atCenterOf(targetAnchorPos));
        if (distSq <= 4.0) {
            return null;
        }

        Vec3 playerPos = mc.player.position();
        Vec3 anchorCenter = Vec3.atCenterOf(targetAnchorPos);
        Vec3 midpoint = playerPos.add(0, 0.5, 0).add(anchorCenter).scale(0.5);
        BlockPos protPos = BlockPos.containing(midpoint.x, midpoint.y, midpoint.z);

        if (mc.player.getBlockY() > targetAnchorPos.getY()) {
            int targetY = (mc.player.getBlockY() + targetAnchorPos.getY()) / 2;
            protPos = new BlockPos((int) Math.floor(midpoint.x), targetY, (int) Math.floor(midpoint.z));
        }

        if (isValidShieldPos(protPos, targetAnchorPos, maxRange)) {
            return protPos;
        }

        Vec3 toPlayer = playerPos.subtract(anchorCenter);
        Direction bestDir = null;
        double maxDot = -Double.MAX_VALUE;
        for (Direction d : Direction.values()) {
            double dot = d.getStepX() * toPlayer.x + d.getStepY() * toPlayer.y + d.getStepZ() * toPlayer.z;
            if (dot > maxDot) {
                maxDot = dot;
                bestDir = d;
            }
        }
        if (bestDir != null) {
            BlockPos frontOfAnchor = targetAnchorPos.relative(bestDir);
            if (isValidShieldPos(frontOfAnchor, targetAnchorPos, maxRange)) {
                return frontOfAnchor;
            }
        }

        if (isValidShieldPos(protPos.below(), targetAnchorPos, maxRange)) {
            return protPos.below();
        }
        if (isValidShieldPos(protPos.above(), targetAnchorPos, maxRange)) {
            return protPos.above();
        }

        return null;
    }

    public static boolean isReplaceable(BlockPos pos) {
        if (mc.level == null || pos == null) return false;
        BlockState blockState = mc.level.getBlockState(pos);
        if (blockState.isAir()) return true;
        return blockState.is(Blocks.SHORT_GRASS) || blockState.is(Blocks.TALL_GRASS)
                || blockState.is(Blocks.FERN) || blockState.is(Blocks.LARGE_FERN)
                || blockState.is(Blocks.DEAD_BUSH) || blockState.is(Blocks.VINE)
                || blockState.is(Blocks.FIRE) || blockState.is(Blocks.SOUL_FIRE)
                || blockState.is(Blocks.WATER) || blockState.is(Blocks.LAVA)
                || blockState.is(Blocks.SNOW) || blockState.is(Blocks.SEAGRASS)
                || blockState.is(Blocks.TALL_SEAGRASS) || blockState.is(Blocks.KELP)
                || blockState.canBeReplaced();
    }

    public static boolean isAnchorCharged(BlockPos pos) {
        if (mc.level == null || pos == null) return false;
        BlockState state = mc.level.getBlockState(pos);
        return state.is(Blocks.RESPAWN_ANCHOR) && state.getValue(RespawnAnchorBlock.CHARGE) > 0;
    }

    public static boolean hasItem(Item item) {
        if (mc.player == null) return false;
        for (int i = 0; i < 9; i++) {
            if (mc.player.getInventory().getItem(i).is(item)) return true;
        }
        return mc.player.getOffhandItem().is(item);
    }

    public static boolean swapTo(Item item) {
        if (mc.player == null) return false;
        for (int i = 0; i < 9; i++) {
            if (mc.player.getInventory().getItem(i).is(item)) {
                PacketUtils.setSelectedSlot(i);
                return true;
            }
        }
        return mc.player.getOffhandItem().is(item);
    }

    public static InteractionHand getHandWithItem(Item item) {
        if (mc.player == null) return InteractionHand.MAIN_HAND;
        if (mc.player.getMainHandItem().is(item)) return InteractionHand.MAIN_HAND;
        if (mc.player.getOffhandItem().is(item)) return InteractionHand.OFF_HAND;
        return InteractionHand.MAIN_HAND;
    }

    public static int findSafeSlotForExplode(int preferredSlot) {
        if (mc.player == null) return preferredSlot;

        ItemStack preferredStack = mc.player.getInventory().getItem(preferredSlot);
        if (!preferredStack.is(Items.GLOWSTONE) && !preferredStack.is(Items.RESPAWN_ANCHOR)) {
            return preferredSlot;
        }

        for (int i = 0; i < 9; i++) {
            if (mc.player.getInventory().getItem(i).isEmpty()) return i;
        }
        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.player.getInventory().getItem(i);
            if (!stack.is(Items.GLOWSTONE) && !stack.is(Items.RESPAWN_ANCHOR)) return i;
        }
        return preferredSlot;
    }

    public static boolean hasLootNearby(BlockPos pos) {
        if (mc.level == null || pos == null) return false;

        AABB searchBox = new AABB(pos).inflate(1.5);
        List<Entity> entities = mc.level.getEntities((Entity) null, searchBox, e -> e instanceof ItemEntity);
        for (Entity entity : entities) {
            if (entity instanceof ItemEntity itemEntity) {
                ItemStack stack = itemEntity.getItem();
                if (stack.isEmpty()) continue;

                Item item = stack.getItem();
                var equippable = stack.get(net.minecraft.core.component.DataComponents.EQUIPPABLE);
                boolean isArmor = equippable != null && equippable.slot().isArmor();
                boolean isSword = item == Items.WOODEN_SWORD || item == Items.STONE_SWORD
                        || item == Items.IRON_SWORD || item == Items.GOLDEN_SWORD
                        || item == Items.DIAMOND_SWORD || item == Items.NETHERITE_SWORD;

                if (isArmor || isSword || item == Items.TOTEM_OF_UNDYING) return true;
            }
        }
        return false;
    }

    public static BlockHitResult getPlayerLookHitResult(double maxRange) {
        if (mc.player == null || mc.level == null) return null;
        Vec3 src = mc.player.getEyePosition();
        Vec3 look = mc.player.getViewVector(1.0f);
        Vec3 end = src.add(look.scale(maxRange));
        BlockHitResult result = mc.level.clip(new ClipContext(
                src, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, mc.player));
        return (result != null && result.getType() == HitResult.Type.BLOCK) ? result : null;
    }

    public static void performBlockInteraction(BlockHitResult hit, InteractionHand hand, SafeAnchor.Mode mode) {
        if (mc.player == null || mc.gameMode == null || hit == null) return;

        boolean wasSneaking = mc.player.isShiftKeyDown();
        if (!wasSneaking) mc.player.setShiftKeyDown(true);

        try {
            if (mode == SafeAnchor.Mode.SILENT) {
                PacketUtils.placeBlock(hit, hand);
            } else {
                if (mc.gameMode.useItemOn(mc.player, hand, hit).consumesAction()) {
                    mc.player.swing(hand);
                } else {
                    mc.gameMode.useItem(mc.player, hand);
                }
            }
        } finally {
            if (!wasSneaking) mc.player.setShiftKeyDown(false);
        }
    }
}
