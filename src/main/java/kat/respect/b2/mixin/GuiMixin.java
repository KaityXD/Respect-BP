package kat.respect.b2.mixin;

import kat.respect.b2.event.EventBus;
import kat.respect.b2.event.events.Render2DEvent;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Fires {@link Render2DEvent} at the tail of the in-game HUD pass so modules
 * (e.g. the ArrayLists HUD) draw on top of the vanilla HUD.
 */
@Mixin(Gui.class)
public class GuiMixin {
    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void respectB2$onExtractRenderState(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker, CallbackInfo ci) {
        try {
            // Cheap listener check first: skip the allocation + dispatch while
            // nothing is subscribed.
            if (!EventBus.INSTANCE.hasListeners(Render2DEvent.class)) return;
            Minecraft mc = Minecraft.getInstance();
            if (mc.level != null && mc.player != null) {
                EventBus.INSTANCE.post(new Render2DEvent(graphics, deltaTracker));
            }
        } catch (Throwable ignored) {
        }
    }
}
