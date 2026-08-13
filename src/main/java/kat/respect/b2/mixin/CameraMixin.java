package kat.respect.b2.mixin;

import kat.respect.b2.module.modules.render.FreeLook;
import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Detaches the camera rotation from the player while FreeLook is up. The override runs inside
 * {@code alignWithEntity}, right after the vanilla rotation was applied and before the third-person
 * orbit offset is moved, so both the look direction and the orbit follow the freelook angles.
 *
 * The player's own rotation is never touched: raycast, attacks and move packets all keep using the
 * real body yaw.
 */
@Mixin(Camera.class)
public abstract class CameraMixin {

    @Shadow
    protected abstract void setRotation(float yRot, float xRot);

    // ordinal 0: minecart branch, ordinal 1: regular branch — same call, different instruction.
    @Inject(method = "alignWithEntity", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/Camera;setRotation(FF)V", ordinal = 0, shift = At.Shift.AFTER))
    private void respectB2$freeLookCameraMinecart(CallbackInfo ci) {
        applyFreeLook();
    }

    @Inject(method = "alignWithEntity", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/Camera;setRotation(FF)V", ordinal = 1, shift = At.Shift.AFTER))
    private void respectB2$freeLookCamera(CallbackInfo ci) {
        applyFreeLook();
    }

    private void applyFreeLook() {
        FreeLook freeLook = FreeLook.get();
        if (freeLook == null) return;
        freeLook.onFrame();
        float yaw = freeLook.getCameraYaw();
        float pitch = freeLook.getCameraPitch();
        if (!Float.isNaN(yaw) && !Float.isNaN(pitch)) {
            setRotation(yaw, pitch);
        }
    }
}