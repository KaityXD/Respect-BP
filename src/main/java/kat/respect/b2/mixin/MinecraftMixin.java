package kat.respect.b2.mixin;

import kat.respect.b2.event.EventBus;
import kat.respect.b2.event.events.ClickAttackEvent;
import kat.respect.b2.event.events.ItemUseEvent;
import kat.respect.b2.rotation.RotationManager;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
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
        ItemUseEvent event = new ItemUseEvent();
        EventBus.INSTANCE.post(event);
        if (event.isCancelled()) {
            ci.cancel();
        }
    }

    /**
     * Manual block placement is disabled while a silent rotation is active: the server
     * believes we look at the aim, so a placement clicked on the real view would be
     * raycast as impossible from the silent rotation ("rotation place" flag). Hooked on
     * the handleKeybinds call sites (the only place the player's own right-click/right-
     * hold reaches startUseItem) so module-driven uses — {@code IMinecraftAccessor
     * .invokeStartUseItem()}, ItemUseUtil — are never blocked.
     */
    @Inject(method = "handleKeybinds", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/Minecraft;startUseItem()V",
            shift = At.Shift.BEFORE), cancellable = true)
    private void respectB2$blockManualPlacement(CallbackInfo ci) {
        Minecraft mc = (Minecraft) (Object) this;
        if (mc.player == null || mc.level == null || mc.screen != null) return;
        if (mc.hitResult == null || mc.hitResult.getType() != HitResult.Type.BLOCK) return;
        if (RotationManager.getPacketRotation() != null) {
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
