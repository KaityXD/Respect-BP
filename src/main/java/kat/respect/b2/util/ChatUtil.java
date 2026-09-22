package kat.respect.b2.util;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

public final class ChatUtil {
    private static final String PREFIX = "§7[§dRespect§7] §f";

    private ChatUtil() {}

    public static void info(String msg) {
        send(PREFIX + msg);
    }

    public static void warn(String msg) {
        send(PREFIX + "§e" + msg);
    }

    public static void error(String msg) {
        send(PREFIX + "§c" + msg);
    }

    public static void send(String msg) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            mc.player.sendSystemMessage(Component.literal(msg));
        }
    }
}
