package kat.respect.b2.mixin;

import kat.respect.b2.module.modules.movement.MovementFix;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.ClientInput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ClientInput.class)
public abstract class ClientInputMixin {

    /**
     * Sprint needs a forward impulse. SILENT can rotate a held W into a strafe, which would drop
     * sprint every time the aura swings, so the sprint checks read the keys the player really held.
     */
    @Inject(method = "hasForwardImpulse", at = @At("HEAD"), cancellable = true)
    private void respectB2$keepSprintWhileCorrecting(CallbackInfoReturnable<Boolean> cir) {
        if (!MovementFix.shouldKeepSprint() || !MovementFix.rawHasForwardImpulse()) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || (Object) this != mc.player.input) return;

        cir.setReturnValue(true);
    }
}
