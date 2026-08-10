package kat.respect.b2.mixin;

import kat.respect.b2.event.EventBus;
import kat.respect.b2.event.events.ClickAttackEvent;
import kat.respect.b2.event.events.ItemUseEvent;
import net.minecraft.client.Minecraft;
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
