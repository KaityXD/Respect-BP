package kat.respect.b2.util;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

public final class NotificationManager {

    public enum Type {
        INFO, SUCCESS, WARNING, ERROR
    }

    public record Notification(String title, String message, Type type,
                               long createdAt, long durationMs) {
        public long getAge(long now) {
            return now - createdAt;
        }

        public boolean isExpired(long now) {
            return getAge(now) >= durationMs;
        }
    }

    private static final int MAX_QUEUE = 32;
    private static final Deque<Notification> QUEUE = new ArrayDeque<>();

    private NotificationManager() {
    }

    public static long getDefaultDurationMs() {
        try {
            return (long) (kat.respect.b2.bridge.NotificationSettings.duration.getValue() * 1000.0);
        } catch (Throwable t) {
            return 3500L;
        }
    }

    public static void push(String title, String message) {
        push(title, message, Type.INFO, getDefaultDurationMs());
    }

    public static void push(String title, String message, Type type) {
        push(title, message, type, getDefaultDurationMs());
    }

    public static void push(String title, String message, long durationMs) {
        push(title, message, Type.INFO, durationMs);
    }

    public static void push(String title, String message, Type type, long durationMs) {
        prune();
        QUEUE.addLast(new Notification(title, message, type, System.currentTimeMillis(), durationMs));
        if (kat.respect.b2.bridge.NotificationSettings.sound.getValue()) {
            try {
                net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
                if (mc != null && mc.getSoundManager() != null) {
                    mc.getSoundManager().play(
                            net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
                                    net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK.value(), 1.6f, 0.4f
                            )
                    );
                }
            } catch (Throwable ignored) {}
        }
    }

    public static List<Notification> snapshot() {
        prune();
        return new ArrayList<>(QUEUE);
    }

    public static void prune() {
        long now = System.currentTimeMillis();
        QUEUE.removeIf(n -> n.isExpired(now));
        int max = kat.respect.b2.bridge.NotificationSettings.maxDisplay.getValueInt();
        int cap = Math.min(MAX_QUEUE, Math.max(1, max));
        while (QUEUE.size() > cap) {
            QUEUE.removeFirst();
        }
    }

    public static void clear() {
        QUEUE.clear();
    }
}
