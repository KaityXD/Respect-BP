package kat.respect.b2.render;

import kat.respect.b2.bridge.ClickGuiSettings;
import kat.respect.b2.render.mobile.MobileRenderer2D;
import kat.respect.b2.util.VulkanUtil;
import net.minecraft.client.gui.GuiGraphicsExtractor;

public final class Renderer2D {

    private static final Blaze3DRenderer2D BLAZE3D = new Blaze3DRenderer2D();
    private static final MobileRenderer2D MOBILE = new MobileRenderer2D();

    private Renderer2D() {}

    public static boolean isMobileActive() {
        return !isForceVulkan();
    }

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
        return VulkanUtil.isVulkan();
    }

    public static boolean isDirectGlActive() {
        return !isForceVulkan() && !VulkanUtil.isVulkan();
    }

    public static IRenderer2D get() {
        if (isForceVulkan()) {
            return BLAZE3D;
        }
        return MOBILE;
    }

    public static MobileRenderer2D getMobile() {
        return MOBILE;
    }

    public static Blaze3DRenderer2D getBlaze3D() {
        return BLAZE3D;
    }

    public static void setGraphics(GuiGraphicsExtractor graphics) {
        BLAZE3D.setGraphics(graphics);
        MOBILE.setGraphics(graphics);
    }
}
