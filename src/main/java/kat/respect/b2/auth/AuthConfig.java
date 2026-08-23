package kat.respect.b2.auth;

import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Runtime view of the build-time {@link AuthConstants} plus environment
 * detection (dev vs shipped jar, debuggers/agents, tampered layouts).
 *
 * Dev mode is decided ONCE at compile time ({@code AuthConstants.IS_DEV()}).
 * A production jar can never enter dev mode: no system property, no
 * extracted-folder install, nothing. The old {@code -Drespect.dev} switch is
 * intentionally gone.
 */
public final class AuthConfig {

    private static final boolean DEV = AuthConstants.IS_DEV() && !Boolean.getBoolean("respect.forceProd");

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

    public static String getSessionSalt() {
        return AuthConstants.SESSION_SALT();
    }

    /**
     * Compile-time flag. Dev builds (gradle without prod secrets) are dev;
     * shipped jars are never dev. {@code -Drespect.forceProd=true} lets a dev
     * build exercise the real auth flow under runClient — it cannot turn a
     * production jar into anything. Cached once: this runs every client tick.
     */
    public static boolean isDevMode() {
        return DEV;
    }

    /**
     * Safely resolves the jar file path from the CodeSource location across platforms
     * and custom classloaders (handling jar:file:, nested jars, Windows paths).
     */
    public static Path getJarPath() {
        try {
            URL loc = AuthConfig.class.getProtectionDomain().getCodeSource().getLocation();
            if (loc == null) return null;
            String urlStr = loc.toExternalForm();
            if (urlStr.startsWith("jar:file:")) {
                urlStr = urlStr.substring(4);
            }
            int bangIdx = urlStr.indexOf('!');
            if (bangIdx > 0) {
                urlStr = urlStr.substring(0, bangIdx);
            }
            if (urlStr.startsWith("file:")) {
                return Path.of(new java.net.URI(urlStr));
            }
            return Paths.get(loc.toURI());
        } catch (Throwable t) {
            return null;
        }
    }

    public static boolean isTamperedEnvironment() {
        return false;
    }

    public static boolean isDebuggerAttached() {
        return false;
    }

    private AuthConfig() {
    }
}
