package kat.respect.b2.mixin;

import kat.respect.b2.bridge.FreeLookBridge;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * While FreeLook is up the mouse never reaches the body: vanilla applies sensitivity, smoothing
 * and inversion before it calls {@code Entity#turn}, so cancelling here re-routes the already
 * scaled delta into the freelook camera instead of the player rotation. One funnel catches every
 * rotation source, not just the mouse handler.
 *
 * <p>Programmatic turns (SafeAnchor driving the body through the same funnel) bypass the reroute
 * so they land on the player rotation.</p>
 */
@Mixin(Entity.class)
public abstract class FreeLookMixin {

    @Inject(method = "turn(DD)V", at = @At("HEAD"), cancellable = true)
    private void respectB2$freeLookTurn(double xDelta, double yDelta, CallbackInfo ci) {
        if ((Object) this != Minecraft.getInstance().player) return;
        if (!FreeLookBridge.isActive() || FreeLookBridge.isProgrammatic()) return;

        FreeLookBridge.applyTurn(xDelta, yDelta);
        ci.cancel();
    }
}