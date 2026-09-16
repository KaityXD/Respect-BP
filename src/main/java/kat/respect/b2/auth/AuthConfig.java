package kat.respect.b2.auth;

import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Path;
import java.nio.file.Paths;

public final class AuthConfig {

    private static final Boolean DEV = detectDev();
    private static final Boolean SELF_CONTAINED = AuthConstants.SELF_CONTAINED();

    public static String getServerUrl() {
        return AuthConstants.SERVER_URL().replaceAll("/+$", "");
    }

    public static String getSpkiPin() {
        return AuthConstants.SPKI_PIN();
    }

    public static String getServerPubkeyB64() {
        return AuthConstants.SERVER_PUBKEY_B64();
    }

    public static String getModuleMasterKeyB64() {
        return AuthConstants.MODULE_MASTER_KEY_B64();
    }

    public static String getSessionSalt() {
        return AuthConstants.SESSION_SALT();
    }

    public static boolean isDevMode() {
        return DEV || SELF_CONTAINED;
    }

    public static boolean isSelfContained() {
        return SELF_CONTAINED;
    }

    public static boolean isDrmEnabled() {
        if (!AuthConstants.DRM_ENABLED()) return false;
        if (Boolean.getBoolean("respect.disableDrm")) return false;
        return true;
    }

    private static boolean detectDev() {
        if (!AuthConstants.SERVER_PUBKEY_B64().isEmpty()) {
            // Production build with baked secrets: dev bypass flags are disabled
            return false;
        }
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
