package kat.respect.b2.mixin;

import kat.respect.b2.bridge.ZoomBridge;
import kat.respect.b2.event.EventBus;
import kat.respect.b2.event.events.KeyEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MouseHandler.class)
public class MouseMixin {
    @Inject(method = "onButton", at = @At("HEAD"))
    private void onMouseClick(long window, net.minecraft.client.input.MouseButtonInfo buttonInfo, int action, CallbackInfo ci) {
        EventBus.INSTANCE.post(new KeyEvent(buttonInfo.button(), action));
    }

    @Inject(method = "onScroll", at = @At("HEAD"), cancellable = true)
    private void respectB2$zoomScroll(long window, double horizontal, double vertical, CallbackInfo ci) {
        if (Minecraft.getInstance().screen == null && ZoomBridge.onMouseScroll(vertical)) {
            ci.cancel();
        }
    }
}
