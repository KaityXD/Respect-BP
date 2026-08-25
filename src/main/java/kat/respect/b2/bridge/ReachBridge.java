package kat.respect.b2.bridge;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Framework hook for the remote Reach module's raycast overrides. Supports
 * multiple hooks (Reach, AutoMace, ...) — the active reach is the max across
 * every registered hook, so modules never clobber each other's extension.
 */
public final class ReachBridge {

    public interface Hook {
        double getActiveReachDistance();

        boolean isVerticalCheckEnabled();
    }

    private static final List<Hook> hooks = new CopyOnWriteArrayList<>();

    public static void register(Hook h) {
        hooks.add(h);
    }

    /** 0 while no hooks: Math.max with the vanilla range is a no-op. */
    public static double getActiveReachDistance() {
        double max = 0.0;
        for (Hook hook : hooks) {
            max = Math.max(max, hook.getActiveReachDistance());
        }
        return max;
    }

    public static boolean isVerticalCheckEnabled() {
        for (Hook hook : hooks) {
            if (hook.isVerticalCheckEnabled()) {
                return true;
            }
        }
        return false;
    }

    private ReachBridge() {
    }
}
