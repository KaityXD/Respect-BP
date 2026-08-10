package kat.respect.b2.mixin;

import kat.respect.b2.event.EventBus;
import kat.respect.b2.event.events.Render3DEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Slice;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Fires {@link Render3DEvent} after all entity features (solid + translucent)
 * have been rendered and flushed, so module geometry is drawn on top of
 * entities instead of underneath them. Still runs before translucent terrain.
 */
@Mixin(LevelRenderer.class)
public class LevelRendererMixin {
    @Inject(
            method = "lambda$addMainPass$0",
            slice = @Slice(
                    from = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher;renderTranslucentFeatures()V")
            ),
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/MultiBufferSource$BufferSource;endBatch()V",
                    ordinal = 0,
                    shift = At.Shift.AFTER
            )
    )
    private void respectB2$onAfterEntityFeatures(CallbackInfo ci) {
        try {
            // Cheap listener check first: skip the per-frame allocation + dispatch
            // entirely while nothing (e.g. SafeAnchor's CAMERA mode) is subscribed.
            if (!EventBus.INSTANCE.hasListeners(Render3DEvent.class)) return;
            Minecraft mc = Minecraft.getInstance();
            if (mc.level != null && mc.gameRenderer != null) {
                float partialTick = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
                EventBus.INSTANCE.post(new Render3DEvent(partialTick));
            }
        } catch (Throwable ignored) {
        }
    }
}
