package kat.respect.b2.util;

import kat.respect.b2.mixin.IMinecraftAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Forces an in-air item use (throw, eat, ...) through {@code Minecraft#startUseItem}
 * regardless of the current crosshair hit. startUseItem branches on mc.hitResult:
 * a BLOCK hit becomes a useItemOn placement and an ENTITY hit an interact, so a
 * module-driven throw must spoof the hit to MISS first — otherwise a block in the
 * (possibly aim-following) crosshair turns the throw into a placement or cancels it.
 */
public final class ItemUseUtil {

    private static final Minecraft mc = Minecraft.getInstance();

    private ItemUseUtil() {
    }

    /** Throws/uses the selected item in air, restoring the previous hit result afterwards. */
    public static void useItemInAir() {
        if (mc.player == null || mc.gameMode == null) return;

        HitResult original = mc.hitResult;
        if (original == null || original.getType() != HitResult.Type.MISS) {
            Vec3 eye = mc.player.getEyePosition();
            mc.hitResult = BlockHitResult.miss(eye, mc.player.getDirection(), BlockPos.containing(eye));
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
