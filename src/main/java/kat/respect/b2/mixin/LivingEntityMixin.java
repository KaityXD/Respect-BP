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

    @ModifyExpressionValue(
            method = "jumpFromGround",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;getYRot()F")
    )
    private float respectB2$jumpBoostYaw(float original) {
        if ((Object) this != Minecraft.getInstance().player) return original;
        return MovementBridge.getMovementYaw(original);
    }

    @Inject(method = "handleEntityEvent",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;onKineticHit()V"))
    private void respectB2$onKineticHit(CallbackInfo ci) {
        if ((Object) this != Minecraft.getInstance().player) return;
        EventBus.INSTANCE.post(new KineticHitEvent());
    }
}
