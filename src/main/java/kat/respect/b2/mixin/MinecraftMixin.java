package kat.respect.b2.mixin;

import kat.respect.b2.event.EventBus;
import kat.respect.b2.event.events.ClickAttackEvent;
import kat.respect.b2.event.events.ItemUseEvent;
import kat.respect.b2.rotation.RotationManager;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Minecraft.class)
public abstract class MinecraftMixin {

    @Inject(method = {"startUseItem", "method_1583"}, at = @At("HEAD"), cancellable = true, require = 0)
    private void respectB2$onStartUseItem(CallbackInfo ci) {
        Minecraft mc = (Minecraft) (Object) this;
        if (mc.player == null || mc.level == null || mc.screen != null) return;

        // While a silent rotation is active the server believes we look at the aim, so
        // a manual block placement clicked on the real view would be raycast as
        // impossible from the silent rotation ("rotation place" flag). Manual block
        // placement is disabled for the duration of the aim; module placements
        // (gameMode.useItemOn directly, e.g. RotationEngine.place) are unaffected.
        if (RotationManager.getPacketRotation() != null && mc.hitResult instanceof BlockHitResult) {
            ci.cancel();
            return;
        }

        ItemUseEvent event = new ItemUseEvent();
        EventBus.INSTANCE.post(event);
        if (event.isCancelled()) {
            ci.cancel();
        }
    }

    @Inject(method = {"startAttack", "method_1536"}, at = @At("HEAD"), cancellable = true, require = 0)
    private void respectB2$onStartAttack(CallbackInfoReturnable<Boolean> cir) {
        Minecraft mc = (Minecraft) (Object) this;
        if (mc.player == null || mc.level == null || mc.screen != null) return;

        ClickAttackEvent clickEvent = new ClickAttackEvent();
        EventBus.INSTANCE.post(clickEvent);
        if (clickEvent.isCancelled()) {
            cir.setReturnValue(false);
        }
    }
}
