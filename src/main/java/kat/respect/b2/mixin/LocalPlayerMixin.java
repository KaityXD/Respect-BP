package kat.respect.b2.mixin;

import kat.respect.b2.bridge.MovementBridge;
import kat.respect.b2.event.EventBus;
import kat.respect.b2.event.events.MotionEvent;
import kat.respect.b2.event.events.PlayerTickEvent;
import kat.respect.b2.rotation.RotationManager;
import kat.respect.b2.util.RotationHandler;
import kat.respect.b2.util.ServerRotationHandler;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LocalPlayer.class)
public class LocalPlayerMixin {

    @Shadow private float yRotLast;

    @Inject(method = {"sendPosition", "method_5859"}, at = @At("HEAD"))
    private void onSendPositionHead(CallbackInfo ci) {
        // Vanilla only emits a rotation-carrying move packet when the REAL rotation
        // changed. Silent aim never moves it, so a stationary player would otherwise
        // never tell the server about the aim — use-item packets would claim rotations
        // the server has not received (BadPacketsJ). Force the rotation-changed
        // condition every tick a silent rotation is held (including the one-tick
        // silentHeld linger after the last aim) so the server always has the current
        // aim, at the normal end-of-tick packet slot — one move packet per tick, no
        // duplicates, no gaps.
        LocalPlayer player = (LocalPlayer) (Object) this;
        if ((RotationHandler.isSilentActive() || RotationHandler.isSilentHeld())
                && !ServerRotationHandler.isHasSilentRotation()) {
            this.yRotLast = player.getYRot() + 0.5F;
        }
    }

    @Inject(method = {"sendPosition", "method_5859"}, at = @At("RETURN"))
    private void onSendPositionPost(CallbackInfo ci) {
        LocalPlayer player = (LocalPlayer) (Object) this;

        // Managed rotation engine: the move packet just went out, so restore the
        // real rotation and the remapped WASD states before the POST MotionEvent
        // and the render thread see them.
        RotationManager.INSTANCE.onSendPositionPost(player);

        if (ServerRotationHandler.isHasSilentRotation()) {
            player.yHeadRot = ServerRotationHandler.getServerYaw();
            player.yBodyRot = ServerRotationHandler.getServerYaw();
        } else if (RotationHandler.isSilentActive()) {
            player.yHeadRot = RotationHandler.getRenderYaw();
            player.yBodyRot = RotationHandler.getRenderYaw();
        }

        RotationHandler.endTick();

        EventBus.INSTANCE.post(new MotionEvent(
                MotionEvent.State.POST,
                player.getX(), player.getY(), player.getZ(),
                player.getYRot(), player.getXRot(), player.onGround()
        ));
    }

    @com.llamalad7.mixinextras.injector.ModifyExpressionValue(
            method = {"sendPosition", "method_5859", "tick", "method_5773"},
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;getYRot()F"),
            require = 0
    )
    private float hookSilentRotationYaw(float original) {
        if (ServerRotationHandler.isHasSilentRotation()) {
            return ServerRotationHandler.getServerYaw();
        }
        if (RotationHandler.isSilentActive()) {
            return RotationHandler.getSilentYaw();
        }
        return original;
    }

    @com.llamalad7.mixinextras.injector.ModifyExpressionValue(
            method = {"sendPosition", "method_5859", "tick", "method_5773"},
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;getXRot()F"),
            require = 0
    )
    private float hookSilentRotationPitch(float original) {
        if (ServerRotationHandler.isHasSilentRotation()) {
            return ServerRotationHandler.getServerPitch();
        }
        if (RotationHandler.isSilentActive()) {
            return RotationHandler.getSilentPitch();
        }
        return original;
    }

    @Inject(method = {"aiStep", "method_6007"}, at = @At("HEAD"))
    private void onAiStepPre(CallbackInfo ci) {
        LocalPlayer player = (LocalPlayer) (Object) this;

        // Managed rotation engine: advance the active controller and apply the
        // managed yaw/pitch to the real rotation before the silent handlers
        // snapshot it, so vanilla sends the rotation with the move packets.
        RotationManager.INSTANCE.onPlayerTickHead(player);

        RotationHandler.startTick();
        RotationHandler.setOriginal(player.getYRot(), player.getXRot());

        // Echo-style server rotation sync: keeps the server yaw tracking the client
        // every tick when no silent rotation is active (AimModulo360 anti-flag).
        if (!ServerRotationHandler.isHasSilentRotation()) {
            ServerRotationHandler.updateServerRotations(player.getYRot(), Mth.clamp(player.getXRot(), -90f, 90f));
        }

        EventBus.INSTANCE.post(new PlayerTickEvent());

        MotionEvent event = new MotionEvent(
                MotionEvent.State.PRE,
                player.getX(), player.getY(), player.getZ(),
                player.getYRot(), player.getXRot(), player.onGround()
        );
        EventBus.INSTANCE.post(event);

        // The skidded echo system feeds sendPosition directly via the hooks above —
        // don't let the PRE override also arm b2's eased silent system, or the two
        // would fight for the packet yaw. Only re-arm when the EVENT itself carries a
        // rotation (HitFlick-style); modules that rotate the player directly (Actual
        // aim assist, FreeLook Sync, anchors, dive bomb...) must not be re-wrapped
        // with the pre-rotation or the server never sees their aim.
        if (!ServerRotationHandler.isHasSilentRotation()
                && (event.getYaw() != RotationHandler.getOriginalYaw() || event.getPitch() != RotationHandler.getOriginalPitch())) {
            RotationHandler.setSilent(event.getYaw(), event.getPitch(), 10.0F);
        }

        if (RotationHandler.isSilentActive() && player.input != null) {
            float forward = (player.input.keyPresses.forward() ? 1.0f : 0.0f) - (player.input.keyPresses.backward() ? 1.0f : 0.0f);
            float strafe = (player.input.keyPresses.left() ? 1.0f : 0.0f) - (player.input.keyPresses.right() ? 1.0f : 0.0f);

            if (forward != 0.0f || strafe != 0.0f) {
                // The keys the server receives (corrected in SILENT, raw in STRICT) are
                // its only view of the movement direction, relative to the sent (silent)
                // yaw. Sprinting at a steep angle off the sent yaw is impossible in
                // vanilla — drop sprint to avoid the flag, unless Sprint Fix is on.
                double moveAngleRad = Math.atan2(-strafe, forward);
                float moveAngleDeg = (float) Math.toDegrees(moveAngleRad);

                if (Math.abs(moveAngleDeg) > 35.0f && player.isSprinting()
                        && !MovementBridge.isSprintFixActive()) {
                    player.setSprinting(false);
                }
            }
        }
    }

    @Inject(method = {"tick", "method_5773"}, at = @At("RETURN"))
    private void onPlayerTickReturn(CallbackInfo ci) {
        LocalPlayer player = (LocalPlayer) (Object) this;

        // Visual sync for silent rotations: sendPosition is not called every tick
        // (e.g. while airborne), so the yHeadRot/yBodyRot sync in onSendPositionPost
        // never fires during a fall and the character model stays pointed at the
        // real view. Sync here every tick instead so the model visibly follows the
        // aim (KillAura feel) whether on the ground or mid-slam.
        if (ServerRotationHandler.isHasSilentRotation()) {
            player.yHeadRot = ServerRotationHandler.getServerYaw();
            player.yBodyRot = ServerRotationHandler.getServerYaw();
        } else if (RotationHandler.isSilentHeld()) {
            player.yHeadRot = RotationHandler.getRenderYaw();
            player.yBodyRot = RotationHandler.getRenderYaw();
        }

        // Fallback restore: sendPosition is not called every tick (e.g. while
        // airborne), so make sure the managed rotation and key remaps never leak
        // past the tick.
        RotationManager.INSTANCE.onPlayerTickReturn(player);
    }
}
