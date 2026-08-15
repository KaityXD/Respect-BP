package kat.respect.b2.bridge;

/**
 * Framework hook for the remote Reach module's raycast overrides.
 */
public final class ReachBridge {

    public interface Hook {
        double getActiveReachDistance();

        boolean isVerticalCheckEnabled();
    }

    private static Hook hook;

    public static void register(Hook h) {
        hook = h;
    }

    /** 0 while no hook: Math.max with the vanilla range is a no-op. */
    public static double getActiveReachDistance() {
        return hook == null ? 0.0 : hook.getActiveReachDistance();
    }

    public static boolean isVerticalCheckEnabled() {
        return hook != null && hook.isVerticalCheckEnabled();
    }

    private ReachBridge() {
    }
}
