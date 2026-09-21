package kat.respect.b2.mixin;

import kat.respect.b2.event.EventBus;
import kat.respect.b2.event.events.Render2DEvent;
import kat.respect.b2.gui.ClickGuiScreen;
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
    private void respectB2$renderOverlay(boolean advanceGameTime, CallbackInfo ci) {
        if (Renderer2D.isForceVulkan()) return;

        Minecraft mc = (Minecraft) (Object) this;
        if (mc.getWindow() == null) return;

        float screenW = mc.getWindow().getGuiScaledWidth();
        float screenH = mc.getWindow().getGuiScaledHeight();

        // 1. Render ClickGui if open
        if (mc.screen instanceof ClickGuiScreen gui) {
            gui.renderMobile();
        }

        // 2. Render HUD overlays (ArrayLists, Notifications, ESP, etc.)
        if (EventBus.INSTANCE.hasListeners(Render2DEvent.class)) {
            boolean isMobile = Renderer2D.isMobileActive();
            if (isMobile && !(mc.screen instanceof ClickGuiScreen)) {
                kat.respect.b2.render.mobile.MobileDraw2D draw2D =
                        kat.respect.b2.render.mobile.MobileDraw2D.getInstance();
                // Only run the Kawase blur pyramid when a glass element asked for it last frame.
                if (draw2D.needsBlur()) {
                    try {
                        draw2D.computeBlur();
                    } catch (Throwable ignored) {}
                }
            }
            Renderer2D.getMobile().begin(screenW, screenH, 1.0f, 1.0f);
            EventBus.INSTANCE.post(new Render2DEvent(null, mc.getDeltaTracker()));
            Renderer2D.getMobile().end();
        }
    }
}
