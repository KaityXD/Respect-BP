package kat.respect.b2.util;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;

/**
 * Shared combat target. Modules with "Same Target" enabled lock onto the same
 * entity: whichever module picks a target publishes it here and the others
 * adopt it instead of running their own scan, so KillAura, AimAssist, AutoMace
 * and TriggerBot all focus the same player.
 */
public final class TargetSync {

    private static final long EXPIRY_MS = 1500L;
    private static final double MAX_DIST = 10.0;

    private static int syncedId = -1;
    private static long lastSetMs = 0L;

    private TargetSync() {
    }

    public static void set(Entity entity) {
        if (entity == null) {
            clear();
            return;
        }
        syncedId = entity.getId();
        lastSetMs = System.currentTimeMillis();
    }

    /** Returns the current synced target if it still exists and is in range. */
    public static Entity get() {
        if (syncedId == -1) return null;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            clear();
            return null;
        }
        if (System.currentTimeMillis() - lastSetMs > EXPIRY_MS) {
            clear();
            return null;
        }
        Entity entity = mc.level.getEntity(syncedId);
        if (entity == null || entity.isRemoved() || !entity.isAlive() || entity == mc.player
                || mc.player.distanceTo(entity) > MAX_DIST) {
            clear();
            return null;
        }
        return entity;
    }

    public static boolean isCurrent(Entity entity) {
        return entity != null && entity.getId() == syncedId;
    }

    public static void clear() {
        syncedId = -1;
        lastSetMs = 0L;
    }
}