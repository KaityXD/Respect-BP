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
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LocalPlayer.class)
public class LocalPlayerMixin {

    @Unique
    private boolean respectB2$inSilentRaycast = false;

    @Inject(method = "raycastHitResult", at = @At("HEAD"), cancellable = true)
    private void respectB2$silentMouseOver(float partialTicks, Entity camera, CallbackInfoReturnable<HitResult> cir) {
        if (respectB2$inSilentRaycast) return;
        if (camera != (Object) this) return;
        float[] rotation = RotationManager.getPacketRotation();
        if (rotation == null) return;

        LocalPlayer player = (LocalPlayer) (Object) this;
        float savedYaw = player.getYRot();
        float savedPitch = player.getXRot();
        player.setYRot(rotation[0]);
        player.yHeadRot = rotation[0];
        player.setXRot(rotation[1]);
        respectB2$inSilentRaycast = true;
        try {
            cir.setReturnValue(((LocalPlayer) (Object) this).raycastHitResult(partialTicks, camera));
        } finally {
            respectB2$inSilentRaycast = false;
            player.setYRot(savedYaw);
            player.yHeadRot = savedYaw;
            player.setXRot(savedPitch);
        }
    }

    @Inject(method = {"sendPosition", "method_5859"}, at = @At("RETURN"))
    private void onSendPositionPost(CallbackInfo ci) {
        LocalPlayer player = (LocalPlayer) (Object) this;

        RotationManager.INSTANCE.onSendPositionPost(player);

        if (ServerRotationHandler.isHasSilentRotation()) {
            RotationHandler.updateRenderBodyYaw(player, ServerRotationHandler.getServerYaw());
            player.yHeadRot = ServerRotationHandler.getServerYaw();
            player.yBodyRot = RotationHandler.getRenderBodyYaw();
        } else if (RotationHandler.isSilentActive()) {
            RotationHandler.updateRenderBodyYaw(player, RotationHandler.getSilentYaw());
            player.yHeadRot = RotationHandler.getRenderYaw();
            player.yBodyRot = RotationHandler.getRenderBodyYaw();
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

    @Inject(
            method = {"aiStep", "method_6007"},
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/ClientInput;tick()V", shift = At.Shift.AFTER)
    )
    private void onInputTick(CallbackInfo ci) {
        RotationManager.INSTANCE.onInputTick((LocalPlayer) (Object) this);
    }

    @Inject(method = {"aiStep", "method_6007"}, at = @At("HEAD"))
    private void onAiStepPre(CallbackInfo ci) {
        LocalPlayer player = (LocalPlayer) (Object) this;

        RotationManager.INSTANCE.onPlayerTickHead(player);

        RotationHandler.startTick();
        RotationHandler.setOriginal(player.getYRot(), player.getXRot());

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

        if (!ServerRotationHandler.isHasSilentRotation()
                && (event.getYaw() != RotationHandler.getOriginalYaw() || event.getPitch() != RotationHandler.getOriginalPitch())) {
            RotationHandler.setSilent(event.getYaw(), event.getPitch(), 10.0F);
        }

        if (!RotationHandler.isRotationSetThisTick()) {
            RotationHandler.updateDecayReturn(player);
        }

        if (RotationHandler.isSilentActive() && player.input != null) {
            float forward = (player.input.keyPresses.forward() ? 1.0f : 0.0f) - (player.input.keyPresses.backward() ? 1.0f : 0.0f);
            float strafe = (player.input.keyPresses.left() ? 1.0f : 0.0f) - (player.input.keyPresses.right() ? 1.0f : 0.0f);

            if (forward != 0.0f || strafe != 0.0f) {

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

        if (ServerRotationHandler.isHasSilentRotation()) {
            player.yHeadRot = ServerRotationHandler.getServerYaw();
            player.yBodyRot = RotationHandler.getRenderBodyYaw();
        } else if (RotationHandler.isSilentHeld()) {
            player.yHeadRot = RotationHandler.getRenderYaw();
            player.yBodyRot = RotationHandler.getRenderBodyYaw();
        } else {
            RotationHandler.clearRenderBodyYaw();
        }

        RotationManager.INSTANCE.onPlayerTickReturn(player);
    }
}
