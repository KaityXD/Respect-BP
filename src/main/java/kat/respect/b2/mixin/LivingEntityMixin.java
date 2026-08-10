package kat.respect.b2.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import kat.respect.b2.module.modules.movement.MovementFix;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;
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
        return MovementFix.getMovementYaw(original);
    }
}
