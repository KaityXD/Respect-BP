package kat.respect.b2.bridge;

public final class FreeLookBridge {

    public interface Hook {

        boolean isCameraActive();

        void applyTurn(double x, double y);

        void onFrame();

        float getCameraYaw();

        float getCameraPitch();

        default boolean capturesTurn() {
            return true;
        }

        default void steerCamera(float yaw, float pitch) {
        }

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

    private static volatile boolean programmatic = false;

    // ------------------------------------------------------------------
    // Per-frame camera context
    //
    // Free cameras have to place themselves on the exact same interpolated
    // position the vanilla camera uses for the current frame, otherwise the
    // camera steps in whole ticks while the rest of the world (and the body)
    // is rendered smoothly - which shows up as jitter while walking.
    // ------------------------------------------------------------------

    private static volatile float partialTick = 1.0f;
    private static volatile boolean eyeAnchorValid = false;
    private static volatile double eyeAnchorX;
    private static volatile double eyeAnchorY;
    private static volatile double eyeAnchorZ;

    /** Called at the start of every {@code Camera.alignWithEntity} pass. */
    public static void beginCameraFrame(float tickDelta) {
        partialTick = tickDelta;
        eyeAnchorValid = false;
    }

    /** Publishes the interpolated camera eye position vanilla computed for this frame. */
    public static void setEyeAnchor(double x, double y, double z) {
        eyeAnchorX = x;
        eyeAnchorY = y;
        eyeAnchorZ = z;
        eyeAnchorValid = true;
    }

    public static boolean hasEyeAnchor() {
        return eyeAnchorValid;
    }

    public static double getEyeAnchorX() {
        return eyeAnchorX;
    }

    public static double getEyeAnchorY() {
        return eyeAnchorY;
    }

    public static double getEyeAnchorZ() {
        return eyeAnchorZ;
    }

    /** Frame partial tick (1.0 = "use current values") so modules can interpolate like vanilla. */
    public static float getPartialTick() {
        return partialTick;
    }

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

    public static boolean capturesTurn() {
        Hook active = getActiveHook();
        return active != null && active.capturesTurn();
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

    public static void steerCamera(float yaw, float pitch) {
        Hook active = getActiveHook();
        if (active != null) {
            active.steerCamera(yaw, pitch);
        }
    }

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
