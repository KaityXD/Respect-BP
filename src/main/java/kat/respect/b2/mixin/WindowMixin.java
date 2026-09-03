package kat.respect.b2.mixin;

import kat.respect.b2.event.EventBus;
import kat.respect.b2.event.events.OverlayRenderEvent;
import kat.respect.b2.gui.ClickGuiScreen;
import kat.respect.b2.nanovg.NanoVGFrame;
import kat.respect.b2.render.Renderer2D;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public class WindowMixin {

    @Inject(
            method = "renderFrame",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/mojang/blaze3d/systems/RenderSystem;flipFrame(Lcom/mojang/blaze3d/TracyFrameCapture;)V"
            )
    )
    private void respectB2$renderNanoVG(boolean advanceGameTime, CallbackInfo ci) {
        Minecraft mc = (Minecraft) (Object) this;
        if (mc.screen instanceof ClickGuiScreen gui && gui.isNanoVGActive()) {
            gui.renderNanoVG();
        }
        // Module overlay pass (Notifications, future HUD elements): drawn on top
        // of everything, including the ClickGUI.
        if (Renderer2D.isNanoVGActive() && EventBus.INSTANCE.hasListeners(OverlayRenderEvent.class)) {
            NanoVGFrame.render((vg, w, h) -> EventBus.INSTANCE.post(new OverlayRenderEvent(vg, w, h)));
        }
    }
}
