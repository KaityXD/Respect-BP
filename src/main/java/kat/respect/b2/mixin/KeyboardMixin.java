package kat.respect.b2.mixin;

import kat.respect.b2.event.EventBus;
import kat.respect.b2.event.events.KeyEvent;
import net.minecraft.client.KeyboardHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(KeyboardHandler.class)
public class KeyboardMixin {
    @Inject(method = "keyPress", at = @At("HEAD"))
    private void onKey(long window, int action, net.minecraft.client.input.KeyEvent event, CallbackInfo ci) {
        if (event.key() != -1) {
            EventBus.INSTANCE.post(new KeyEvent(event.key(), action));
        }
    }
}
