package kat.respect.b2.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import kat.respect.b2.bridge.MovementBridge;
import kat.respect.b2.event.EventBus;
import kat.respect.b2.event.events.KineticHitEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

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
     * Kinetic-weapon hit feedback: {@code handleEntityEvent((byte)2)} only resolves to
     * {@code onKineticHit()} when the server confirmed one of OUR kinetic strikes dealt
     * damage (KineticWeapon.damageEntities broadcasts event 2 to the attacker after a
     * successful stabAttack). That is the strike's damage tick, one round-trip late —
     * the hook modules need to react to a spear charge / mace smash that really landed.
     */
    @Inject(method = "handleEntityEvent",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;onKineticHit()V"))
    private void respectB2$onKineticHit(CallbackInfo ci) {
        if ((Object) this != Minecraft.getInstance().player) return;
        EventBus.INSTANCE.post(new KineticHitEvent());
    }
}
