package kat.respect.b2.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import kat.respect.b2.module.modules.movement.MovementFix;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Entity.class)
public abstract class EntityMixin {

    /**
     * {@code moveRelative} turns the movement input into world motion using the entity yaw. While a
     * rotation is spoofed the server only knows the spoofed yaw, so the client has to build its
     * motion on that same yaw or the two can never agree.
     */
    @ModifyExpressionValue(
            method = "moveRelative",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getYRot()F")
    )
    private float respectB2$movementBasisYaw(float original) {
        if ((Object) this != Minecraft.getInstance().player) return original;
        return MovementFix.getMovementYaw(original);
    }
}
