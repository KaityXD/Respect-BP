package kat.respect.b2.mixin;

import kat.respect.b2.bridge.FreeLookBridge;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Entity.class)
public abstract class FreeLookMixin {

    @Inject(method = "turn(DD)V", at = @At("HEAD"), cancellable = true)
    private void respectB2$freeLookTurn(double xDelta, double yDelta, CallbackInfo ci) {
        if ((Object) this != Minecraft.getInstance().player) return;
        if (!FreeLookBridge.capturesTurn() || FreeLookBridge.isProgrammatic()) return;

        FreeLookBridge.applyTurn(xDelta, yDelta);
        ci.cancel();
    }
}
