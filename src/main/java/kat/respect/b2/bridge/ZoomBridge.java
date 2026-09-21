package kat.respect.b2.bridge;

public final class ZoomBridge {

    public interface Hook {
        boolean isZoomActive();

        double getFov(double originalFov);

        boolean shouldScaleSensitivity();

        double getSensitivityScale();

        boolean onMouseScroll(double vertical);

        boolean isThirdPersonActive();

        double getThirdPersonDistance(double original);
    }

    private static volatile Hook hook;

    public static void register(Hook h) {
        hook = h;
    }

    public static void unregister(Hook h) {
        if (hook == h) {
            hook = null;
        }
    }

    public static boolean isActive() {
        Hook h = hook;
        return h != null && h.isZoomActive();
    }

    public static double getFov(double original) {
        Hook h = hook;
        return h == null ? original : h.getFov(original);
    }

    public static boolean shouldScaleSensitivity() {
        Hook h = hook;
        return h != null && h.shouldScaleSensitivity();
    }

    public static double getSensitivityScale() {
        Hook h = hook;
        return h == null ? 1.0 : h.getSensitivityScale();
    }

    public static boolean onMouseScroll(double vertical) {
        Hook h = hook;
        return h != null && h.onMouseScroll(vertical);
    }

    public static boolean isThirdPersonActive() {
        Hook h = hook;
        return h != null && h.isThirdPersonActive();
    }

    public static double getThirdPersonDistance(double original) {
        Hook h = hook;
        return h == null ? original : h.getThirdPersonDistance(original);
    }

    private ZoomBridge() {
    }
}
