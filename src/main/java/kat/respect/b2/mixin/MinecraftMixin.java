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

    @Inject(method = "handleKeybinds", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/Minecraft;startUseItem()V",
            shift = At.Shift.BEFORE))
    private void respectB2$onKeyUseItem(CallbackInfo ci) {
        Minecraft mc = (Minecraft) (Object) this;
        if (mc.player == null || mc.level == null || mc.screen != null) return;
        if (kat.respect.b2.rotation.RotationGcdHelper.isSilentRotating() && kat.respect.b2.rotation.RotationGcdHelper.isHumanInputActive()) {
            kat.respect.b2.rotation.RotationGcdHelper.snapBackHumanAction();
        }
    }

    @Inject(method = {"startAttack", "method_1536"}, at = @At("HEAD"), cancellable = true, require = 0)
    private void respectB2$onStartAttack(CallbackInfoReturnable<Boolean> cir) {
        Minecraft mc = (Minecraft) (Object) this;
        if (mc.player == null || mc.level == null || mc.screen != null) return;

        if (kat.respect.b2.rotation.RotationGcdHelper.isSilentRotating() && kat.respect.b2.rotation.RotationGcdHelper.isHumanInputActive()) {
            kat.respect.b2.rotation.RotationGcdHelper.snapBackHumanAction();
        }

        ClickAttackEvent clickEvent = new ClickAttackEvent();
        EventBus.INSTANCE.post(clickEvent);
        if (clickEvent.isCancelled()) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = {"continueAttack", "method_1524"}, at = @At("HEAD"), require = 0)
    private void respectB2$onContinueAttack(boolean leftClick, CallbackInfo ci) {
        if (leftClick) {
            Minecraft mc = (Minecraft) (Object) this;
            if (mc.player == null || mc.level == null || mc.screen != null) return;
            if (kat.respect.b2.rotation.RotationGcdHelper.isSilentRotating() && kat.respect.b2.rotation.RotationGcdHelper.isHumanInputActive()) {
                kat.respect.b2.rotation.RotationGcdHelper.snapBackHumanAction();
            }
        }
    }
}
