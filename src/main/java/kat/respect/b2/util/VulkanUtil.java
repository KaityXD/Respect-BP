package kat.respect.b2.util;

import net.fabricmc.loader.api.FabricLoader;

/**
 * Runtime graphics device and backend detection utility.
 * Identifies whether the client is running on OpenGL, VulkanMod, or native Vulkan.
 */
public final class VulkanUtil {

    private static Boolean vulkanDetected = null;

    private VulkanUtil() {}

    /**
     * Returns true if the client is running on Vulkan (either VulkanMod or MC 26.2+ VulkanDevice).
     */
    public static boolean isVulkan() {
        if (vulkanDetected != null) {
            return vulkanDetected;
        }

        // 1. Check if VulkanMod is active in the environment
        if (FabricLoader.getInstance().isModLoaded("vulkanmod")) {
            vulkanDetected = true;
            return true;
        }

        // 2. Check for Minecraft 26.2+ Blaze3D Vulkan Device / backend via reflection
        try {
            Class<?> renderSystemClass = Class.forName("com.mojang.blaze3d.systems.RenderSystem");
            java.lang.reflect.Method getDeviceMethod = renderSystemClass.getMethod("getDevice");
            Object device = getDeviceMethod.invoke(null);
            if (device != null) {
                String devName = device.getClass().getName().toLowerCase();
                if (devName.contains("vulkan")) {
                    vulkanDetected = true;
                    return true;
                }
                try {
                    java.lang.reflect.Method getBackend = device.getClass().getMethod("getBackend");
                    Object backend = getBackend.invoke(device);
                    if (backend != null && backend.getClass().getName().toLowerCase().contains("vulkan")) {
                        vulkanDetected = true;
                        return true;
                    }
                } catch (NoSuchMethodException ignored) {}
            }
        } catch (Throwable ignored) {}

        vulkanDetected = false;
        return false;
    }

    /**
     * Returns true if the client is running on an active OpenGL backend.
     */
    public static boolean isOpenGL() {
        return !isVulkan();
    }
}
