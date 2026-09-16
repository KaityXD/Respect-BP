package harness;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

/**
 * Headless diagnostics + verification that the client jar's mixin config applies to the real
 * Minecraft classes it targets.
 *
 * <p>Runs under Fabric Loader's no-game-provider mode (Knot) with a cut down mixin config that
 * only declares {@code CameraMixin}. Loading {@code net.minecraft.client.Camera} forces Mixin to
 * transform it; a failing injector (bad name, bad descriptor, unresolvable shadow) aborts class
 * loading, and a successful merge leaves the handler methods on the target class.</p>
 */
public final class MixinApplyHarness {

    private static final String[] CAMERA_HANDLERS = {
            "respectB2$beginCameraFrame",
            "respectB2$captureEyeAnchor",
            "respectB2$captureEyeAnchorRiding",
            "respectB2$applyFreeCamera",
            "captureEyeAnchor"
    };

    public static void main(String[] args) throws Exception {
        Class<?> camera = Class.forName("net.minecraft.client.Camera");
        System.out.println("DIAG Camera classloader: " + camera.getClassLoader());
        System.out.println("DIAG Camera loaded from: " + camera.getProtectionDomain().getCodeSource());
        try {
            Class.forName("kat.respect.b2.mixin.CameraMixin");
            System.out.println("DIAG CameraMixin was loadable as a plain class (unexpected)");
        } catch (Throwable t) {
            // Expected: Mixin refuses to let mixin classes be loaded as regular classes.
            Throwable root = t;
            while (root.getCause() != null && root.getCause() != root) root = root.getCause();
            System.out.println("DIAG direct classload of CameraMixin refused as expected: " + root.getMessage());
        }

        List<String> missing = new ArrayList<>();
        List<String> present = new ArrayList<>();
        for (String expected : CAMERA_HANDLERS) {
            Method found = null;
            for (Method candidate : camera.getDeclaredMethods()) {
                // Mixin keeps the handler name but prefixes merged injector methods with
                // "handler$<hash>$", so match on the suffix rather than equality.
                if (candidate.getName().equals(expected) || candidate.getName().endsWith("$" + expected)) {
                    found = candidate;
                    break;
                }
            }
            if (found == null) {
                missing.add(expected);
                System.out.println("[FAIL] handler not merged: " + expected);
            } else {
                present.add(expected);
                System.out.println("[ OK ] " + found.getName() + " " + Modifier.toString(found.getModifiers())
                        + " merged into " + camera.getName());
            }
        }

        System.out.println("RESULT: " + present.size() + "/" + CAMERA_HANDLERS.length
                + " CameraMixin handlers present on net.minecraft.client.Camera");
        if (!missing.isEmpty()) {
            throw new IllegalStateException("CameraMixin did not apply: " + missing);
        }
    }
}
