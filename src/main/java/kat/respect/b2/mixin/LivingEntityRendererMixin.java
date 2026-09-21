package kat.respect.b2.mixin;

import kat.respect.b2.util.RotationHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntityRenderer.class)
public class LivingEntityRendererMixin {

    @Unique private float respectB2$originalYaw;
    @Unique private float respectB2$originalYawO;
    @Unique private float respectB2$originalPitch;
    @Unique private float respectB2$originalPitchO;
    @Unique private float respectB2$originalHeadYaw;
    @Unique private float respectB2$originalHeadYawO;
    @Unique private float respectB2$originalBodyYaw;
    @Unique private float respectB2$originalBodyYawO;

    @Inject(method = "extractRenderState", at = @At("HEAD"))
    private void onExtractRenderStateHead(LivingEntity entity, LivingEntityRenderState state, float f, CallbackInfo ci) {
        if (entity == Minecraft.getInstance().player && RotationHandler.isSilentHeld()) {
            float rYaw = RotationHandler.getRenderYaw();
            float prevRYaw = RotationHandler.getPrevRenderYaw();
            float rPitch = RotationHandler.getRenderPitch();
            float prevRPitch = RotationHandler.getPrevRenderPitch();

            respectB2$originalYaw = entity.getYRot();
            respectB2$originalYawO = entity.yRotO;
            respectB2$originalPitch = entity.getXRot();
            respectB2$originalPitchO = entity.xRotO;
            respectB2$originalHeadYaw = entity.yHeadRot;
            respectB2$originalHeadYawO = entity.yHeadRotO;
            respectB2$originalBodyYaw = entity.yBodyRot;
            respectB2$originalBodyYawO = entity.yBodyRotO;

            entity.setYRot(rYaw);
            entity.yRotO = prevRYaw;
            entity.setXRot(rPitch);
            entity.xRotO = prevRPitch;
            entity.yHeadRot = rYaw;
            entity.yHeadRotO = prevRYaw;
            entity.yBodyRot = RotationHandler.getRenderBodyYaw();
            entity.yBodyRotO = RotationHandler.getPrevRenderBodyYaw();
        }
    }

    @Inject(method = "extractRenderState", at = @At("RETURN"))
    private void onExtractRenderStateReturn(LivingEntity entity, LivingEntityRenderState state, float f, CallbackInfo ci) {
        if (entity == Minecraft.getInstance().player && RotationHandler.isSilentHeld()) {
            entity.setYRot(respectB2$originalYaw);
            entity.yRotO = respectB2$originalYawO;
            entity.setXRot(respectB2$originalPitch);
            entity.xRotO = respectB2$originalPitchO;
            entity.yHeadRot = respectB2$originalHeadYaw;
            entity.yHeadRotO = respectB2$originalHeadYawO;
            entity.yBodyRot = respectB2$originalBodyYaw;
            entity.yBodyRotO = respectB2$originalBodyYawO;
        }
    }

    @Inject(method = "getRenderType", at = @At("RETURN"), cancellable = true)
    private void respectB2$translucentRenderType(LivingEntityRenderState state, boolean bodyVisible, boolean isTranslucent, boolean isOutline, org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<net.minecraft.client.renderer.rendertype.RenderType> cir) {
        float alpha = kat.respect.b2.util.CameraFadeUtil.calculateProximityAlpha(state);
        if (alpha < 0.999f && alpha > 0.005f) {
            net.minecraft.resources.Identifier texture = ((LivingEntityRenderer<?, LivingEntityRenderState, ?>) (Object) this).getTextureLocation(state);
            cir.setReturnValue(net.minecraft.client.renderer.rendertype.RenderTypes.entityTranslucentCullItemTarget(texture));
        }
    }

    @Inject(method = "submit(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V", at = @At("HEAD"), cancellable = true)
    private void respectB2$cullIfTooClose(LivingEntityRenderState state, com.mojang.blaze3d.vertex.PoseStack poseStack, net.minecraft.client.renderer.SubmitNodeCollector submitNodeCollector, net.minecraft.client.renderer.state.level.CameraRenderState cameraRenderState, CallbackInfo ci) {
        float alpha = kat.respect.b2.util.CameraFadeUtil.calculateProximityAlpha(state);
        if (alpha <= 0.005f) {
            ci.cancel();
        }
    }

    @Inject(method = "getModelTint", at = @At("RETURN"), cancellable = true)
    private void respectB2$cameraProximityFade(LivingEntityRenderState state, org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Integer> cir) {
        float alpha = kat.respect.b2.util.CameraFadeUtil.calculateProximityAlpha(state);
        if (alpha < 0.999f) {
            int a = (int) (alpha * 255.0f);
            int orig = cir.getReturnValue();
            cir.setReturnValue((a << 24) | (orig & 0x00FFFFFF));
        }
    }
}
