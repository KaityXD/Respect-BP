package kat.respect.b2.mixin;

import kat.respect.b2.bridge.FreeLookBridge;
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

    @Shadow
    protected abstract void setPosition(double x, double y, double z);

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
        FreeLookBridge.onFrame();
        float yaw = FreeLookBridge.getCameraYaw();
        float pitch = FreeLookBridge.getCameraPitch();
        if (!Float.isNaN(yaw) && !Float.isNaN(pitch)) {
            setRotation(yaw, pitch);
        }
    }

    /**
     * FreeCam: after the vanilla camera settled on the entity, snap it to the
     * detached position (and re-apply the freecam rotation) so no entity-relative
     * orbit or clip adjustment can fight it.
     */
    @Inject(method = "alignWithEntity", at = @At("TAIL"))
    private void respectB2$freeCamPosition(CallbackInfo ci) {
        if (!FreeLookBridge.overridesPosition()) return;
        double x = FreeLookBridge.getCameraX();
        double y = FreeLookBridge.getCameraY();
        double z = FreeLookBridge.getCameraZ();
        if (Double.isNaN(x) || Double.isNaN(y) || Double.isNaN(z)) return;
        setPosition(x, y, z);
        float yaw = FreeLookBridge.getCameraYaw();
        float pitch = FreeLookBridge.getCameraPitch();
        if (!Float.isNaN(yaw) && !Float.isNaN(pitch)) {
            setRotation(yaw, pitch);
        }
    }
}