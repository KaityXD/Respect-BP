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
