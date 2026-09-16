package kat.respect.b2.module.modules.combat.crystalaura;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

public class ClutchPlacementPathUtils {

    public static Vec3[] createFaceCorners(int facingIndex, double minX, double minY, double minZ,
                                           double maxX, double maxY, double maxZ) {
        return switch (facingIndex) {
            case 0 -> // DOWN
                    new Vec3[]{new Vec3(minX, minY, minZ), new Vec3(minX, minY, maxZ), new Vec3(maxX, minY, maxZ), new Vec3(maxX, minY, minZ)};
            case 1 -> // UP
                    new Vec3[]{new Vec3(minX, maxY, minZ), new Vec3(maxX, maxY, minZ), new Vec3(maxX, maxY, maxZ), new Vec3(minX, maxY, maxZ)};
            case 2 -> // NORTH
                    new Vec3[]{new Vec3(minX, minY, minZ), new Vec3(maxX, minY, minZ), new Vec3(maxX, maxY, minZ), new Vec3(minX, maxY, minZ)};
            case 3 -> // SOUTH
                    new Vec3[]{new Vec3(minX, minY, maxZ), new Vec3(maxX, minY, maxZ), new Vec3(maxX, maxY, maxZ), new Vec3(minX, maxY, maxZ)};
            case 4 -> // WEST
                    new Vec3[]{new Vec3(minX, minY, minZ), new Vec3(minX, minY, maxZ), new Vec3(minX, maxY, maxZ), new Vec3(minX, maxY, minZ)};
            case 5 -> // EAST
                    new Vec3[]{new Vec3(maxX, minY, minZ), new Vec3(maxX, minY, maxZ), new Vec3(maxX, maxY, maxZ), new Vec3(maxX, maxY, minZ)};
            default -> new Vec3[0];
        };
    }

    public static boolean isExpectedBlockHit(HitResult rayTrace, BlockPos blockPos, int facingIndex) {
        if (rayTrace == null || rayTrace.getType() != HitResult.Type.BLOCK) return false;
        if (!(rayTrace instanceof BlockHitResult blockHit)) return false;
        if (blockHit.getDirection().get3DDataValue() != facingIndex) return false;
        return blockHit.getBlockPos().equals(blockPos);
    }

    public static boolean isBlockFaceVisible(Vec3 eyePosition, Level level, BlockPos blockPos, Direction facing) {
        if (facing == null) return true;
        BlockState state = level.getBlockState(blockPos);
        VoxelShape shape = state.getShape(level, blockPos);
        AABB bounds = shape.isEmpty() ? new AABB(blockPos) : shape.bounds().move(blockPos);
        double eyeX = eyePosition.x;
        double eyeY = eyePosition.y;
        double eyeZ = eyePosition.z;
        return switch (facing.get3DDataValue()) {
            case 1 -> eyeY > bounds.maxY;
            case 0 -> bounds.minY > eyeY;
            case 2 -> bounds.minZ > eyeZ;
            case 3 -> eyeZ > bounds.maxZ;
            case 4 -> bounds.minX > eyeX;
            case 5 -> eyeX > bounds.maxX;
            default -> false;
        };
    }

    public static float calculateRotationDistance(Vec3 source, Vec3 target, float yaw, float pitch) {
        double deltaX = target.x - source.x;
        double deltaY = target.y - source.y;
        double deltaZ = target.z - source.z;
        double horizontalDistance = Math.sqrt(deltaX * deltaX + deltaZ * deltaZ);
        float targetYaw = (float) (Math.atan2(-deltaX, deltaZ) * 180.0 / Math.PI);
        float targetPitch = (float) (-Math.atan2(deltaY, horizontalDistance) * 180.0 / Math.PI);
        float absoluteYawDelta = Math.abs(Mth.wrapDegrees(targetYaw - yaw));
        float absolutePitchDelta = Math.abs(Mth.wrapDegrees(targetPitch - pitch));
        return (float) Math.sqrt(absoluteYawDelta * absoluteYawDelta + absolutePitchDelta * absolutePitchDelta);
    }

    public static Vec3 findBestPlacementHitPoint(LocalPlayer player, Level level, Vec3 eyePosition,
                                                 BlockPos supportBlock, Direction facing,
                                                 float yaw, float pitch) {
        if (facing == null) {
            BlockState state = level.getBlockState(supportBlock);
            VoxelShape shape = state.getShape(level, supportBlock);
            AABB bounds = shape.isEmpty() ? new AABB(supportBlock) : shape.bounds().move(supportBlock);
            return bounds.getCenter();
        }
        BlockState state = level.getBlockState(supportBlock);
        VoxelShape shape = state.getShape(level, supportBlock);
        AABB bounds = (shape.isEmpty() ? new AABB(supportBlock) : shape.bounds().move(supportBlock)).deflate(0.002);
        Vec3i direction = facing.getUnitVec3i();
        double width = bounds.maxX - bounds.minX;
        double depth = bounds.maxZ - bounds.minZ;
        double height = bounds.maxY - bounds.minY;
        double directionX = direction.getX();
        double directionY = direction.getY();
        double directionZ = direction.getZ();
        double bestRotationDistance = Double.MAX_VALUE;
        Vec3 bestHitPoint = null;
        int facingIndex = facing.get3DDataValue();
        for (int horizontalInset = 0; horizontalInset <= 70; horizontalInset += 10) {
            double horizontalScale = 1.0 - (double) horizontalInset / 100.0;
            double insetX = width / 2.0 * horizontalScale;
            double insetZ = height / 2.0 * horizontalScale;
            double minX = bounds.minX + (directionX > 0.0 ? width : (directionX < 0.0 ? 0.0 : insetX));
            double minZ = bounds.minZ + (directionZ > 0.0 ? depth : (directionZ < 0.0 ? 0.0 : insetZ));
            double maxX = bounds.maxX - (directionX < 0.0 ? width : (directionX > 0.0 ? 0.0 : insetX));
            double maxZ = bounds.maxZ - (directionZ < 0.0 ? depth : (directionZ > 0.0 ? 0.0 : insetZ));
            for (int verticalInset = 0; verticalInset <= 70; verticalInset += 10) {
                double verticalScale = 1.0 - (double) verticalInset / 100.0;
                double insetY = depth / 2.0 * verticalScale;
                double minY = bounds.minY + (directionY > 0.0 ? height : (directionY < 0.0 ? 0.0 : insetY));
                double maxY = bounds.maxY - (directionY < 0.0 ? height : (directionY > 0.0 ? 0.0 : insetY));
                Vec3[] corners = createFaceCorners(facingIndex, minX, minY, minZ, maxX, maxY, maxZ);
                for (Vec3 corner : corners) {
                    double rotationDistance = calculateRotationDistance(eyePosition, corner, yaw, pitch);
                    if (rotationDistance >= bestRotationDistance || rotationDistance <= 0.5) {
                        if (verticalInset == 0) break;
                        continue;
                    }
                    BlockHitResult rayTrace = level.clip(new ClipContext(eyePosition, corner,
                            ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
                    if (!isExpectedBlockHit(rayTrace, supportBlock, facingIndex)) continue;
                    bestRotationDistance = rotationDistance;
                    bestHitPoint = corner;
                    if (bestRotationDistance < 1.0) {
                        return bestHitPoint;
                    }
                }
            }
        }
        return bestHitPoint;
    }
}
