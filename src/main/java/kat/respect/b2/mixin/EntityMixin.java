package kat.respect.b2.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import kat.respect.b2.bridge.MovementBridge;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Entity.class)
public abstract class EntityMixin {

    /**
     * {@code moveRelative} turns the movement input into world motion using the entity yaw. While a
     * rotation is spoofed the server only knows the spoofed yaw, so the client has to build its
     * motion on that same yaw or the two can never agree.
     *
     * <p>Steerable mounts (horse, strider, camel, ...) set their own yaw from the rider's, so the
     * server-side mount yaw is the rider's spoofed yaw — the client-side mount simulation has to
     * run on it too or the mount drifts sideways. Vehicles with an independent heading (boats,
     * minecarts) don't move through {@code moveRelative} and are left alone.</p>
     */
    @ModifyExpressionValue(
            method = "moveRelative",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getYRot()F")
    )
    private float respectB2$movementBasisYaw(float original) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return original;
        if ((Object) this == mc.player) {
            return MovementBridge.getMovementYaw(original);
        }
        Entity self = (Entity) (Object) this;
        if (self instanceof LivingEntity && self.getControllingPassenger() == mc.player) {
            return MovementBridge.getMovementYaw(original);
        }
        return original;
    }
}
