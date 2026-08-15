package kat.respect.b2.bridge;

/**
 * Framework hook so mixins can drive the remote FreeLook module without a
 * compile-time reference to its class. The module registers itself on load.
 */
public final class FreeLookBridge {

    public interface Hook {
        boolean isEnabled();

        void applyTurn(double x, double y);

        void onFrame();

        float getCameraYaw();

        float getCameraPitch();
    }

    private static Hook hook;

    public static void register(Hook h) {
        hook = h;
    }

    public static boolean isActive() {
        return hook != null && hook.isEnabled();
    }

    public static void applyTurn(double x, double y) {
        if (hook != null && hook.isEnabled()) hook.applyTurn(x, y);
    }

    public static void onFrame() {
        if (hook != null) hook.onFrame();
    }

    public static float getCameraYaw() {
        return hook == null ? Float.NaN : hook.getCameraYaw();
    }

    public static float getCameraPitch() {
        return hook == null ? Float.NaN : hook.getCameraPitch();
    }

    private FreeLookBridge() {
    }
}
