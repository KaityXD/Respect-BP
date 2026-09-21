package kat.respect.b2.mixin;

import kat.respect.b2.bridge.FreeLookBridge;
import kat.respect.b2.bridge.ZoomBridge;
import net.minecraft.client.Camera;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Lets FreeCam/FreeLook drive the vanilla camera.
 *
 * <p>The ordering below is deliberate and is what removes the camera jitter while the real
 * body is moving:</p>
 *
 * <ol>
 *   <li>{@code HEAD} - publish this frame's partial tick and invalidate the previous anchor.
 *       Vanilla computes the camera position as {@code lerp(prevPos, pos, partialTick)}, so any
 *       free camera anchored on the raw (tick-quantized) player position steps once per tick
 *       while the rest of the scene is rendered smoothly.</li>
 *   <li>After the vanilla {@code setPosition} call - capture the exact interpolated eye position
 *       vanilla just computed (this happens before the third-person zoom offset is applied).</li>
 *   <li>{@code TAIL} - run the module frame update against this frame's anchor, then apply the
 *       module rotation and, when requested, the module position.</li>
 * </ol>
 */
@Mixin(Camera.class)
public abstract class CameraMixin {

    @Shadow
    protected abstract void setRotation(float yRot, float xRot);

    @Shadow
    protected abstract void setPosition(double x, double y, double z);

    @Shadow
    public abstract Vec3 position();

    @Shadow
    public abstract boolean isDetached();

    @Inject(method = "alignWithEntity(F)V", at = @At("HEAD"))
    private void respectB2$beginCameraFrame(float tickDelta, CallbackInfo ci) {
        FreeLookBridge.beginCameraFrame(tickDelta);
    }

    @Inject(method = "alignWithEntity(F)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/Camera;setPosition(DDD)V", shift = At.Shift.AFTER))
    private void respectB2$captureEyeAnchor(CallbackInfo ci) {
        captureEyeAnchor();
    }

    @Inject(method = "alignWithEntity(F)V", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/Camera;setPosition(Lnet/minecraft/world/phys/Vec3;)V", shift = At.Shift.AFTER))
    private void respectB2$captureEyeAnchorRiding(CallbackInfo ci) {
        captureEyeAnchor();
    }

    @Inject(method = "alignWithEntity(F)V", at = @At("TAIL"))
    private void respectB2$applyFreeCamera(CallbackInfo ci) {
        // First person never gets the third-person zoom pass, and a sleeping entity gets a small
        // offset applied afterwards - in both cases the final vanilla position is the eye anchor.
        if (!isDetached()) {
            captureEyeAnchor();
        }

        FreeLookBridge.onFrame();

        float yaw = FreeLookBridge.getCameraYaw();
        float pitch = FreeLookBridge.getCameraPitch();
        if (!Float.isNaN(yaw) && !Float.isNaN(pitch)) {
            setRotation(yaw, pitch);
        }

        if (!FreeLookBridge.overridesPosition()) return;

        double x = FreeLookBridge.getCameraX();
        double y = FreeLookBridge.getCameraY();
        double z = FreeLookBridge.getCameraZ();
        if (Double.isNaN(x) || Double.isNaN(y) || Double.isNaN(z)) return;
        setPosition(x, y, z);
    }

    private void captureEyeAnchor() {
        Vec3 pos = position();
        if (pos != null) {
            FreeLookBridge.setEyeAnchor(pos.x, pos.y, pos.z);
        }
    }

    @Inject(method = "calculateFov(F)F", at = @At("RETURN"), cancellable = true)
    private void respectB2$zoomFov(float tickDelta, CallbackInfoReturnable<Float> cir) {
        if (ZoomBridge.isActive()) {
            cir.setReturnValue((float) ZoomBridge.getFov(cir.getReturnValue()));
        }
    }

    @Inject(method = "getMaxZoom(F)F", at = @At("RETURN"), cancellable = true)
    private void respectB2$zoomMaxDistance(float original, CallbackInfoReturnable<Float> cir) {
        if (ZoomBridge.isThirdPersonActive()) {
            cir.setReturnValue((float) ZoomBridge.getThirdPersonDistance(cir.getReturnValue()));
        }
    }
}
