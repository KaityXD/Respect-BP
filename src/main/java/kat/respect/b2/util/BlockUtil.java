package kat.respect.b2.util;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.phys.BlockHitResult;

public final class BlockUtil {
    private static final Minecraft mc = Minecraft.getInstance();

    private BlockUtil() {}

    public static boolean isAnchorCharged(BlockPos pos) {
        if (isBlockAtPosition(pos, Blocks.RESPAWN_ANCHOR)) {
            return mc.level != null && mc.level.getBlockState(pos).getValue(RespawnAnchorBlock.CHARGE) != 0;
        }
        return false;
    }

    public static boolean isAnchorNotCharged(BlockPos pos) {
        if (isBlockAtPosition(pos, Blocks.RESPAWN_ANCHOR)) {
            return mc.level != null && mc.level.getBlockState(pos).getValue(RespawnAnchorBlock.CHARGE) == 0;
        }
        return false;
    }

    public static boolean isBlockAtPosition(final BlockPos blockPos, final Block block) {
        if (mc.level == null) return false;
        return mc.level.getBlockState(blockPos).getBlock() == block;
    }

    public static void interactWithBlock(final BlockHitResult blockHitResult, final boolean shouldSwingHand) {
        if (mc.gameMode == null || mc.player == null) return;
        final InteractionResult result = mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, blockHitResult);
        if (result.consumesAction() && shouldSwingHand) {
            mc.player.swing(InteractionHand.MAIN_HAND);
        }
    }
}
