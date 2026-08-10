package kat.respect.b2.mixin;

import kat.respect.b2.gui.ClickGuiScreen;
import kat.respect.b2.nanovg.NativeNvg;
import net.minecraft.client.Minecraft;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public class WindowMixin {

    // Set after a render failure so we stop trying (the GL failure is permanent).
    private static boolean nanoVgBroken = false;

    @Inject(
            method = "renderFrame",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/mojang/blaze3d/systems/RenderSystem;flipFrame(Lcom/mojang/blaze3d/TracyFrameCapture;)V"
            )
    )
    private void respectB2$renderNanoVG(boolean advanceGameTime, CallbackInfo ci) {
        // Under VulkanMod the GUI is drawn in the vanilla extraction pass
        // (ClickGuiScreen.renderNative) instead — NanoVG's GL backend cannot run.
        if (nanoVgBroken || NativeNvg.active()) return;

        Minecraft mc = (Minecraft) (Object) this;
        if (mc.screen instanceof ClickGuiScreen gui) {
            try {
                gui.renderNanoVG();
            } catch (Throwable t) {
                nanoVgBroken = true;
                LoggerFactory.getLogger("respect-b2")
                        .error("NanoVG rendering failed (no OpenGL context?); ClickGUI rendering disabled", t);
            }
        }
    }
}
