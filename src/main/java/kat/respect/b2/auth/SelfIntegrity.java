package kat.respect.b2.auth;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Self-integrity: sha256 of the jar this code is running from. Sent to the
 * server at login; the server rejects jars whose hash isn't the pinned
 * release hash. A patched/cracked jar has different bytes and gets refused
 * before any module is ever delivered. Defense in depth — the check itself
 * can be patched like everything else client-side, but it's one more thing
 * a cracker has to find and keep finding in every release.
 */
public final class SelfIntegrity {

    private static volatile String cached;

    /** sha256 hex of the running jar, or "" in dev (classes directory). */
    public static String jarHash() {
        String v = cached;
        if (v != null) return v;
        v = compute();
        cached = v;
        return v;
    }

    private static String compute() {
        try {
            if (AuthConfig.isDevMode()) return "";
            Path jar = AuthConfig.getJarPath();
            if (jar == null || !Files.isRegularFile(jar)) return "";
            byte[] digest = CryptoUtil.sha256(Files.readAllBytes(jar));
            StringBuilder sb = new StringBuilder(64);
            for (byte b : digest) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private SelfIntegrity() {
    }
}
