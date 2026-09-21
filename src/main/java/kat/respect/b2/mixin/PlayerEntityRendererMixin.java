package kat.respect.b2.mixin;

import kat.respect.b2.bridge.FreeLookBridge;
import kat.respect.b2.util.RotationUtil;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Avatar;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AvatarRenderer.class)
public abstract class PlayerEntityRendererMixin {

    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/Avatar;Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;F)V", at = @At("RETURN"))
    private void respectB2$applyThirdPersonRotations(Avatar avatar, AvatarRenderState state, float tickDelta, CallbackInfo info) {
        if (!(avatar instanceof AbstractClientPlayer player)) return;
        if (!player.isLocalPlayer()) return;

        if (RotationUtil.isUsingSilentRotation()) {
            float silentYaw = RotationUtil.getSilentYaw();
            float silentPitch = RotationUtil.getSilentPitch();

            state.yRot = 0f;
            state.bodyRot = Mth.rotLerp(tickDelta, player.yBodyRotO, player.yBodyRot);
            state.xRot = silentPitch;
        }

        Minecraft mc = Minecraft.getInstance();
        if (FreeLookBridge.isActive() && mc.gameRenderer != null) {
            Camera camera = mc.gameRenderer.getMainCamera();
            if (camera != null) {
                Vec3 camPos = camera.position();
                AABB box = player.getBoundingBox();
                double cx = Mth.clamp(camPos.x, box.minX, box.maxX);
                double cy = Mth.clamp(camPos.y, box.minY, box.maxY);
                double cz = Mth.clamp(camPos.z, box.minZ, box.maxZ);
                double dist = camPos.distanceTo(new Vec3(cx, cy, cz));

                double maxDist = 1.75;
                if (dist < maxDist) {
                    state.isInvisible = true;
                    state.isInvisibleToPlayer = false;
                    state.isSpectator = true;
                }
            }
        }
    }
}
