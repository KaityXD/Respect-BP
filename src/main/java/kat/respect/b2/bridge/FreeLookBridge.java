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

    private static final java.util.List<Hook> hooks = new java.util.concurrent.CopyOnWriteArrayList<>();

    public static void register(Hook h) {
        if (h != null && !hooks.contains(h)) {
            hooks.add(h);
        }
    }

    public static void unregister(Hook h) {
        hooks.remove(h);
    }

    private static Hook getActiveHook() {
        for (int i = hooks.size() - 1; i >= 0; i--) {
            Hook h = hooks.get(i);
            if (h != null && h.isEnabled()) {
                return h;
            }
        }
        return null;
    }

    public static boolean isActive() {
        return getActiveHook() != null;
    }

    public static void applyTurn(double x, double y) {
        Hook active = getActiveHook();
        if (active != null) active.applyTurn(x, y);
    }

    public static void onFrame() {
        for (Hook h : hooks) {
            if (h != null && h.isEnabled()) {
                h.onFrame();
            }
        }
    }

    public static float getCameraYaw() {
        Hook active = getActiveHook();
        return active == null ? Float.NaN : active.getCameraYaw();
    }

    public static float getCameraPitch() {
        Hook active = getActiveHook();
        return active == null ? Float.NaN : active.getCameraPitch();
    }

    private FreeLookBridge() {
    }
}
