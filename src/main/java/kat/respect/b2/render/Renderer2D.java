package kat.respect.b2.render;

import kat.respect.b2.bridge.ClickGuiSettings;
import kat.respect.b2.nanovg.NanoVGService;
import kat.respect.b2.util.VulkanUtil;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Global 2D rendering manager. Automatically routes drawing commands to NanoVG (OpenGL)
 * or Blaze3D / Vulkan (Minecraft 26.2+ / VulkanMod / Mobile) dynamically.
 */
public final class Renderer2D {

    private static final NanoVGRenderer2D NANOVG = new NanoVGRenderer2D();
    private static final Blaze3DRenderer2D BLAZE3D = new Blaze3DRenderer2D();

    private Renderer2D() {}

    public static boolean isForceVulkan() {
        if (Boolean.getBoolean("respect.forceVulkan")
                || "blaze3d".equalsIgnoreCase(System.getProperty("respect.renderer"))
                || "vulkan".equalsIgnoreCase(System.getProperty("respect.renderer"))) {
            return true;
        }
        try {
            if (ClickGuiSettings.renderEngine != null && ClickGuiSettings.renderEngine.isMode("Blaze3D (Vulkan)")) {
                return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    public static boolean isForceNanoVG() {
        if (Boolean.getBoolean("respect.forceNanoVG")
                || "nanovg".equalsIgnoreCase(System.getProperty("respect.renderer"))
                || "gl".equalsIgnoreCase(System.getProperty("respect.renderer"))) {
            return true;
        }
        try {
            if (ClickGuiSettings.renderEngine != null && ClickGuiSettings.renderEngine.isMode("NanoVG (GL)")) {
                return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    public static boolean isNanoVGActive() {
        if (isForceVulkan()) {
            return false;
        }
        if (isForceNanoVG()) {
            return NanoVGService.isAvailable();
        }
        return NanoVGService.isAvailable() && !VulkanUtil.isVulkan();
    }

    public static IRenderer2D get() {
        if (isNanoVGActive()) {
            return NANOVG;
        }
        return BLAZE3D;
    }

    public static NanoVGRenderer2D getNanoVG() {
        return NANOVG;
    }

    public static Blaze3DRenderer2D getBlaze3D() {
        return BLAZE3D;
    }

    public static void setGraphics(GuiGraphicsExtractor graphics) {
        BLAZE3D.setGraphics(graphics);
    }
}
