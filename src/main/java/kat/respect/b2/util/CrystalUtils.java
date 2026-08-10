package kat.respect.b2.util;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import java.util.List;

public final class CrystalUtils {
    private static final Minecraft mc = Minecraft.getInstance();

    private CrystalUtils() {}

    public static boolean canPlaceCrystalClient(BlockPos block) {
        if (mc.level == null) return false;
        BlockState blockState = mc.level.getBlockState(block);
        if (!blockState.is(Blocks.OBSIDIAN) && !blockState.is(Blocks.BEDROCK))
            return false;

        return canPlaceCrystalClientAssumeObsidian(block);
    }

    public static boolean canPlaceCrystalClientAssumeObsidian(BlockPos block) {
        if (mc.level == null) return false;
        BlockPos blockPos2 = block.above();
        if (!mc.level.getBlockState(blockPos2).isAir())
            return false;

        double d = blockPos2.getX();
        double e = blockPos2.getY();
        double f = blockPos2.getZ();

        List<Entity> list = mc.level.getEntities((Entity) null, new AABB(d, e, f, d + 1.0D, e + 2.0D, f + 1.0D));
        return list.isEmpty();
    }
}
