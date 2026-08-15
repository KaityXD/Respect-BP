package kat.respect.b2.mixin;

import kat.respect.b2.bridge.ReachBridge;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Feeds Reach into the vanilla crosshair pick. The 26.1.2 bytecode of
 * LocalPlayer.raycastHitResult calls entityInteractionRange with the receiver
 * type LocalPlayer as the Methodref owner, so the redirect target is
 * LocalPlayer.entityInteractionRange (the method itself is declared on Player).
 */
@Mixin(LocalPlayer.class)
public class ReachMixin {

    @Redirect(
            method = "raycastHitResult",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;entityInteractionRange()D")
    )
    private double respectB2$extendReach(LocalPlayer player, float partialTick, Entity camera) {
        return Math.max(ReachBridge.getActiveReachDistance(), player.entityInteractionRange());
    }

    /** Vape's Vertical Check: a target more than 0.2 blocks above/below you is not hittable. */
    @Inject(method = "raycastHitResult", at = @At("RETURN"), cancellable = true)
    private void respectB2$verticalCheck(float partialTick, Entity camera, CallbackInfoReturnable<HitResult> cir) {
        if (!ReachBridge.isVerticalCheckEnabled()) return;
        LocalPlayer player = (LocalPlayer) (Object) this;
        if (cir.getReturnValue() instanceof EntityHitResult ehr) {
            Entity target = ehr.getEntity();
            if (Math.abs(target.getY() - player.getY()) > 0.2) {
                cir.setReturnValue(BlockHitResult.miss(player.getEyePosition(), Direction.UP, BlockPos.ZERO));
            }
        }
    }
}
