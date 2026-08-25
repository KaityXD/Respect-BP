package kat.respect.b2.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import kat.respect.b2.bridge.MovementBridge;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LivingEntity.class)
public abstract class LivingEntityMixin {

    /**
     * The sprint jump boost is added along the entity yaw. The server recomputes it from the yaw it
     * was sent, so while correcting it has to come off the spoofed yaw like the rest of the motion.
     */
    @ModifyExpressionValue(
            method = "jumpFromGround",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;getYRot()F")
    )
    private float respectB2$jumpBoostYaw(float original) {
        if ((Object) this != Minecraft.getInstance().player) return original;
        return MovementBridge.getMovementYaw(original);
    }

    /**
     * Elytra steering runs on the look angle, not {@code moveRelative}. While a rotation is
     * spoofed the server (and every simulation check) rebuilds the glide from the spoofed
     * yaw/pitch, so the client's fall-flying movement has to use the same basis or the glide
     * desyncs. Rebuilds {@code calculateViewVector} from the movement rotation.
     */
    @ModifyExpressionValue(
            method = "updateFallFlyingMovement",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;getLookAngle()Lnet/minecraft/world/phys/Vec3;")
    )
    private Vec3 respectB2$elytraMovementLookAngle(Vec3 original) {
        if ((Object) this != Minecraft.getInstance().player) return original;
        LivingEntity self = (LivingEntity) (Object) this;
        float yaw = MovementBridge.getMovementYaw(self.getYRot());
        float pitch = MovementBridge.getMovementPitch(self.getXRot());

        float pitchRad = pitch * ((float) Math.PI / 180F);
        float yawRad = -yaw * ((float) Math.PI / 180F);
        float yawCos = Mth.cos(yawRad);
        float yawSin = Mth.sin(yawRad);
        float pitchCos = Mth.cos(pitchRad);
        float pitchSin = Mth.sin(pitchRad);
        return new Vec3(yawSin * pitchCos, -pitchSin, yawCos * pitchCos);
    }
}
