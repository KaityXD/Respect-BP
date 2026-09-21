package kat.respect.b2.util;

import kat.respect.b2.mixin.IMinecraftAccessor;
import kat.respect.b2.rotation.RotationManager;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

public final class ItemUseUtil {

    private static final Minecraft mc = Minecraft.getInstance();

    private ItemUseUtil() {
    }

    public static void useItemInAir() {
        if (mc.player == null || mc.gameMode == null) return;

        HitResult original = mc.hitResult;
        if (original == null || original.getType() != HitResult.Type.MISS) {
            Vec3 eye = mc.player.getEyePosition();
            net.minecraft.core.Direction dir = mc.player.getDirection();
            float[] packetRot = RotationManager.getPacketRotation();
            if (packetRot != null) {
                dir = net.minecraft.core.Direction.fromYRot(packetRot[0]);
            }
            mc.hitResult = BlockHitResult.miss(eye, dir, BlockPos.containing(eye));
        }
        try {
            ((IMinecraftAccessor) mc).invokeStartUseItem();
        } finally {
            if (original != null) {
                mc.hitResult = original;
            }
        }
    }
}
