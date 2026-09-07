package kat.respect.b2.bridge;

/**
 * Framework hook so mixins can drive the remote FreeLook module without a
 * compile-time reference to its class. The module registers itself on load.
 */
public final class FreeLookBridge {

    public interface Hook {
        /** True when this hook wants to own the camera right now (not the module toggle state). */
        boolean isCameraActive();

        void applyTurn(double x, double y);

        void onFrame();

        float getCameraYaw();

        float getCameraPitch();

        /** Steers the owned camera to absolute angles (used by camera-mode rotation). */
        default void steerCamera(float yaw, float pitch) {
        }

        /** True when this hook also detaches the camera POSITION (FreeCam). */
        default boolean overridesPosition() {
            return false;
        }

        default double getCameraX() {
            return 0;
        }

        default double getCameraY() {
            return 0;
        }

        default double getCameraZ() {
            return 0;
        }
    }

    private static final java.util.List<Hook> hooks = new java.util.concurrent.CopyOnWriteArrayList<>();

    /**
     * Set while a module is programmatically injecting mouse turns (e.g. the
     * SafeAnchor macro driving the body through the vanilla input funnel).
     * While true, {@code Entity.turn} reaches the player instead of being
     * rerouted into the freelook camera.
     */
    private static volatile boolean programmatic = false;

    public static void setProgrammatic(boolean v) {
        programmatic = v;
    }

    public static boolean isProgrammatic() {
        return programmatic;
    }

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
            if (h != null && h.isCameraActive()) {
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
            if (h != null && h.isCameraActive()) {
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

    /** Steers the active camera hook to absolute angles; no-op when no hook owns the camera. */
    public static void steerCamera(float yaw, float pitch) {
        Hook active = getActiveHook();
        if (active != null) {
            active.steerCamera(yaw, pitch);
        }
    }

    /** True when the active hook detaches the camera position (FreeCam). */
    public static boolean overridesPosition() {
        Hook active = getActiveHook();
        return active != null && active.overridesPosition();
    }

    public static double getCameraX() {
        Hook active = getActiveHook();
        return active == null ? Double.NaN : active.getCameraX();
    }

    public static double getCameraY() {
        Hook active = getActiveHook();
        return active == null ? Double.NaN : active.getCameraY();
    }

    public static double getCameraZ() {
        Hook active = getActiveHook();
        return active == null ? Double.NaN : active.getCameraZ();
    }

    private FreeLookBridge() {
    }
}
