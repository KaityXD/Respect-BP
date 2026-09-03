package kat.respect.b2.mixin;

import kat.respect.b2.event.EventBus;
import kat.respect.b2.event.events.Render2DEvent;
import kat.respect.b2.render.Renderer2D;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Fires {@link Render2DEvent} at the tail of the in-game HUD extraction, so
 * modules (e.g. Notifications) can draw 2D overlays every rendered frame on
 * the Blaze3D renderer (Vulkan / mobile). On the NanoVG renderer the overlay
 * pass happens in {@code WindowMixin} instead.
 */
@Mixin(Gui.class)
public class GuiMixin {

    @Inject(method = "extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/DeltaTracker;)V",
            at = @At("RETURN"))
    private void respectB2$postRender2D(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker, CallbackInfo ci) {
        Renderer2D.setGraphics(graphics);
        if (EventBus.INSTANCE.hasListeners(Render2DEvent.class)) {
            EventBus.INSTANCE.post(new Render2DEvent(graphics, deltaTracker));
        }
    }
}
