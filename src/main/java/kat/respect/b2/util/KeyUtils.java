package kat.respect.b2.util;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;

public final class KeyUtils {
    private static final Minecraft mc = Minecraft.getInstance();

    private KeyUtils() {}

    public static InputConstants.Key keyOf(KeyMapping keyMapping) {
        if (keyMapping == null) return null;
        try {
            java.lang.reflect.Field f = KeyMapping.class.getDeclaredField("key");
            f.setAccessible(true);
            return (InputConstants.Key) f.get(keyMapping);
        } catch (Exception e) {
            return null;
        }
    }

    public static void clearClickCount(KeyMapping keyMapping) {
        if (keyMapping == null) return;
        try {
            java.lang.reflect.Field f = KeyMapping.class.getDeclaredField("clickCount");
            f.setAccessible(true);
            f.setInt(keyMapping, 0);
        } catch (Exception ignored) {}
    }

    public static void simulateClick(KeyMapping keyMapping) {
        if (keyMapping == null) return;
        try {
            java.lang.reflect.Field f = KeyMapping.class.getDeclaredField("clickCount");
            f.setAccessible(true);
            f.setInt(keyMapping, f.getInt(keyMapping) + 1);
            keyMapping.setDown(true);
            keyMapping.setDown(false);
        } catch (Exception ignored) {}
    }

    public static boolean isKeyPressed(int key) {
        if (key == -1 || key == GLFW.GLFW_KEY_UNKNOWN) return false;
        if (mc.getWindow() == null) return false;
        long handle = mc.getWindow().handle();
        if (handle == 0L) return false;

        if (key < 8) {
            return GLFW.glfwGetMouseButton(handle, key) == GLFW.GLFW_PRESS;
        } else {
            return GLFW.glfwGetKey(handle, key) == GLFW.GLFW_PRESS;
        }
    }
}
