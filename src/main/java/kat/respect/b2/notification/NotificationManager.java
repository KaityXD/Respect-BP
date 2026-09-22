package kat.respect.b2.notification;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

public final class NotificationManager {
    public static final NotificationManager INSTANCE = new NotificationManager();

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
    private final Deque<Notification> queue = new ArrayDeque<>();

    private NotificationManager() {
    }

    public long getDefaultDurationMs() {
        try {
            return (long) (kat.respect.b2.bridge.NotificationSettings.duration.getValue() * 1000.0);
        } catch (Throwable t) {
            return 3500L;
        }
    }

    public void push(String title, String message) {
        push(title, message, Type.INFO, getDefaultDurationMs());
    }

    public void push(String title, String message, Type type) {
        push(title, message, type, getDefaultDurationMs());
    }

    public void push(String title, String message, long durationMs) {
        push(title, message, Type.INFO, durationMs);
    }

    public synchronized void push(String title, String message, Type type, long durationMs) {
        prune();
        queue.addLast(new Notification(title, message, type, System.currentTimeMillis(), durationMs));

        try {
            if (kat.respect.b2.bridge.NotificationSettings.sound.getValue()) {
                net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
                if (mc != null && mc.getSoundManager() != null) {
                    mc.getSoundManager().play(
                            net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
                                    net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK.value(), 1.6f, 0.4f
                            )
                    );
                }
            }
        } catch (Throwable ignored) {}
    }

    public void info(String title, String message) {
        push(title, message, Type.INFO);
    }

    public void success(String title, String message) {
        push(title, message, Type.SUCCESS);
    }

    public void warning(String title, String message) {
        push(title, message, Type.WARNING);
    }

    public void error(String title, String message) {
        push(title, message, Type.ERROR);
    }

    public synchronized List<Notification> snapshot() {
        prune();
        return new ArrayList<>(queue);
    }

    public synchronized void prune() {
        long now = System.currentTimeMillis();
        queue.removeIf(n -> n.isExpired(now));
        int max = 8;
        try {
            max = kat.respect.b2.bridge.NotificationSettings.maxDisplay.getValueInt();
        } catch (Throwable ignored) {}
        int cap = Math.min(MAX_QUEUE, Math.max(1, max));
        while (queue.size() > cap) {
            queue.removeFirst();
        }
    }

    public synchronized void clear() {
        queue.clear();
    }
}
