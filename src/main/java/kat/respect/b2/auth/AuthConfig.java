package kat.respect.b2.auth;

import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Runtime view of the build-time {@link AuthConstants} plus environment
 * detection (dev vs shipped jar).
 */
public final class AuthConfig {

    private static final Boolean DEV = detectDev();
    private static final Boolean SELF_CONTAINED = AuthConstants.SELF_CONTAINED();

    public static String getServerUrl() {
        return AuthConstants.SERVER_URL().replaceAll("/+$", "");
    }

    /** Empty in dev builds — pinning off. */
    public static String getSpkiPin() {
        return AuthConstants.SPKI_PIN();
    }

    /** Empty in dev builds — signature checks off. */
    public static String getServerPubkeyB64() {
        return AuthConstants.SERVER_PUBKEY_B64();
    }

    public static String getModuleMasterKeyB64() {
        return AuthConstants.MODULE_MASTER_KEY_B64();
    }

    public static String getSessionSalt() {
        return AuthConstants.SESSION_SALT();
    }

    /**
     * True when running from a classes directory (loom dev environment) or
     * when -Drespect.dev=true. Shipped jars are never dev.
     */
    public static boolean isDevMode() {
        return DEV || SELF_CONTAINED;
    }

    /**
     * True when this jar was built with -PrespectSelfContained=true: modules
     * are embedded in the jar and the auth server is never contacted.
     */
    public static boolean isSelfContained() {
        return SELF_CONTAINED;
    }

    private static boolean detectDev() {
        // -Drespect.forceProd=true lets you test the real auth flow under runClient
        if (Boolean.getBoolean("respect.forceProd")) return false;
        if (Boolean.getBoolean("respect.dev")) return true;
        try {
            URL loc = AuthConfig.class.getProtectionDomain().getCodeSource().getLocation();
            if (loc == null) return true;
            Path p = Paths.get(loc.toURI());
            return java.nio.file.Files.isDirectory(p);
        } catch (URISyntaxException | IllegalArgumentException e) {
            return false;
        }
    }

    /** Best-effort debugger detection (checks JVMTI agent args). */
    public static boolean isDebuggerAttached() {
        try {
            java.lang.management.RuntimeMXBean rt = java.lang.management.ManagementFactory.getRuntimeMXBean();
            String args = String.join(" ", rt.getInputArguments());
            return args.contains("-agentlib:jdwp") || args.contains("-Xrunjdwp")
                    || args.contains("jdwp");
        } catch (Throwable t) {
            return false;
        }
    }

    private AuthConfig() {
    }
}
