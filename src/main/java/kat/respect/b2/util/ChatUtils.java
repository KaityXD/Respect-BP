package kat.respect.b2.util;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

public final class ChatUtils {
    private static final String PREFIX = "§7[§dRespect§7] §f";

    private ChatUtils() {
    }

    public static void info(String message) {
        send(PREFIX + message);
    }

    public static void warn(String message) {
        send(PREFIX + "§e" + message);
    }

    public static void error(String message) {
        send(PREFIX + "§c" + message);
    }

    private static void send(String message) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            mc.player.sendSystemMessage(Component.literal(message));
        }
    }
}
