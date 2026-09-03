package kat.respect.b2.util;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * Framework-level queue for the Notifications module. Client code (config
 * load/save, commands) and modules alike push popups:
 *
 * <pre>
 * NotificationManager.push("Velocity", "Knockback cancelled");
 * NotificationManager.push("Config", "Config loaded", NotificationManager.Type.SUCCESS, 3000);
 * </pre>
 *
 * The queue lives in the client jar, so callers do not need the Notifications
 * module loaded or enabled — the popup simply won't render until it is.
 */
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

    public static void push(String title, String message) {
        push(title, message, Type.INFO, 4000);
    }

    public static void push(String title, String message, Type type) {
        push(title, message, type, 4000);
    }

    public static void push(String title, String message, long durationMs) {
        push(title, message, Type.INFO, durationMs);
    }

    public static void push(String title, String message, Type type, long durationMs) {
        prune();
        QUEUE.addLast(new Notification(title, message, type, System.currentTimeMillis(), durationMs));
    }

    /** Live snapshot, oldest entries dropped. Caller renders and prunes. */
    public static List<Notification> snapshot() {
        prune();
        return new ArrayList<>(QUEUE);
    }

    /** Drops entries whose lifetime is over. */
    public static void prune() {
        long now = System.currentTimeMillis();
        QUEUE.removeIf(n -> n.isExpired(now));
        while (QUEUE.size() > MAX_QUEUE) {
            QUEUE.removeFirst();
        }
    }

    /** Forgets everything currently queued. */
    public static void clear() {
        QUEUE.clear();
    }
}
