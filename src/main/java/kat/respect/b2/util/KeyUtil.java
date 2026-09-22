package kat.respect.b2.util;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;

public final class KeyUtil {
    private static final Minecraft mc = Minecraft.getInstance();

    private KeyUtil() {}

    public static InputConstants.Key keyOf(KeyMapping mapping) {
        if (mapping == null) return null;
        try {
            java.lang.reflect.Field f = KeyMapping.class.getDeclaredField("key");
            f.setAccessible(true);
            return (InputConstants.Key) f.get(mapping);
        } catch (Exception e) {
            return null;
        }
    }

    public static void clearClick(KeyMapping mapping) {
        if (mapping == null) return;
        try {
            java.lang.reflect.Field f = KeyMapping.class.getDeclaredField("clickCount");
            f.setAccessible(true);
            f.setInt(mapping, 0);
        } catch (Exception ignored) {}
    }

    public static void click(KeyMapping mapping) {
        if (mapping == null) return;
        try {
            java.lang.reflect.Field f = KeyMapping.class.getDeclaredField("clickCount");
            f.setAccessible(true);
            f.setInt(mapping, f.getInt(mapping) + 1);
            mapping.setDown(true);
            mapping.setDown(false);
        } catch (Exception ignored) {}
    }

    public static boolean isDown(int key) {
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

    public static String name(int key) {
        return kat.respect.b2.module.setting.KeySetting.keyName(key);
    }

    public static int code(String keyName) {
        if (keyName == null || keyName.trim().isEmpty()) return GLFW.GLFW_KEY_UNKNOWN;
        String n = keyName.trim().toUpperCase();
        if (n.equals("NONE") || n.equals("UNKNOWN")) return GLFW.GLFW_KEY_UNKNOWN;
        if (n.length() == 1) {
            char c = n.charAt(0);
            if (c >= 'A' && c <= 'Z') return GLFW.GLFW_KEY_A + (c - 'A');
            if (c >= '0' && c <= '9') return GLFW.GLFW_KEY_0 + (c - '0');
        }
        return switch (n) {
            case "SPACE" -> GLFW.GLFW_KEY_SPACE;
            case "LSHIFT", "L-SHIFT", "SHIFT" -> GLFW.GLFW_KEY_LEFT_SHIFT;
            case "RSHIFT", "R-SHIFT" -> GLFW.GLFW_KEY_RIGHT_SHIFT;
            case "LCTRL", "L-CTRL", "CTRL", "CONTROL" -> GLFW.GLFW_KEY_LEFT_CONTROL;
            case "RCTRL", "R-CTRL" -> GLFW.GLFW_KEY_RIGHT_CONTROL;
            case "LALT", "L-ALT", "ALT" -> GLFW.GLFW_KEY_LEFT_ALT;
            case "RALT", "R-ALT" -> GLFW.GLFW_KEY_RIGHT_ALT;
            case "TAB" -> GLFW.GLFW_KEY_TAB;
            case "ENTER", "RETURN" -> GLFW.GLFW_KEY_ENTER;
            case "ESC", "ESCAPE" -> GLFW.GLFW_KEY_ESCAPE;
            case "BACKSPACE" -> GLFW.GLFW_KEY_BACKSPACE;
            case "DEL", "DELETE" -> GLFW.GLFW_KEY_DELETE;
            case "INS", "INSERT" -> GLFW.GLFW_KEY_INSERT;
            case "HOME" -> GLFW.GLFW_KEY_HOME;
            case "END" -> GLFW.GLFW_KEY_END;
            case "PGUP", "PAGE_UP" -> GLFW.GLFW_KEY_PAGE_UP;
            case "PGDN", "PAGE_DOWN" -> GLFW.GLFW_KEY_PAGE_DOWN;
            case "UP" -> GLFW.GLFW_KEY_UP;
            case "DOWN" -> GLFW.GLFW_KEY_DOWN;
            case "LEFT" -> GLFW.GLFW_KEY_LEFT;
            case "RIGHT" -> GLFW.GLFW_KEY_RIGHT;
            case "CAPS", "CAPSLOCK" -> GLFW.GLFW_KEY_CAPS_LOCK;
            case "F1" -> GLFW.GLFW_KEY_F1;
            case "F2" -> GLFW.GLFW_KEY_F2;
            case "F3" -> GLFW.GLFW_KEY_F3;
            case "F4" -> GLFW.GLFW_KEY_F4;
            case "F5" -> GLFW.GLFW_KEY_F5;
            case "F6" -> GLFW.GLFW_KEY_F6;
            case "F7" -> GLFW.GLFW_KEY_F7;
            case "F8" -> GLFW.GLFW_KEY_F8;
            case "F9" -> GLFW.GLFW_KEY_F9;
            case "F10" -> GLFW.GLFW_KEY_F10;
            case "F11" -> GLFW.GLFW_KEY_F11;
            case "F12" -> GLFW.GLFW_KEY_F12;
            case "LCLICK", "MOUSE1" -> GLFW.GLFW_MOUSE_BUTTON_LEFT;
            case "RCLICK", "MOUSE2" -> GLFW.GLFW_MOUSE_BUTTON_RIGHT;
            case "MCLICK", "MOUSE3" -> GLFW.GLFW_MOUSE_BUTTON_MIDDLE;
            case "M4", "MOUSE4" -> GLFW.GLFW_MOUSE_BUTTON_4;
            case "M5", "MOUSE5" -> GLFW.GLFW_MOUSE_BUTTON_5;
            default -> {
                if (n.startsWith("KEY-")) {
                    try {
                        yield Integer.parseInt(n.substring(4));
                    } catch (NumberFormatException ignored) {}
                }
                yield GLFW.GLFW_KEY_UNKNOWN;
            }
        };
    }
}
