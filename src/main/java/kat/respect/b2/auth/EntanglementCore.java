package kat.respect.b2.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;

public final class EntanglementCore {

    private static volatile boolean active = false;
    private static volatile float aimScalar = 0.0f;
    private static volatile float renderScalar = 0.0f;
    private static byte[] sessionFingerprint = new byte[32];

    private EntanglementCore() {}

    public static synchronized void activate(SessionStore.Session session) {
        if (session == null || session.token == null || session.hwidHash == null) {
            poison();
            return;
        }

        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(session.token.getBytes(StandardCharsets.UTF_8));
            md.update((byte) ':');
            md.update(session.hwidHash.getBytes(StandardCharsets.UTF_8));
            md.update((byte) ':');
            md.update(String.valueOf(session.expiresAt).getBytes(StandardCharsets.UTF_8));
            sessionFingerprint = md.digest();

            // Derive deterministic operational factors
            int b0 = sessionFingerprint[0] & 0xFF;
            int b1 = sessionFingerprint[1] & 0xFF;

            // Mathematical invariant: (b0 ^ b0) + 1.0f == 1.0f
            aimScalar = (float) ((b0 ^ b0) + 1);
            renderScalar = (float) ((b1 ^ b1) + 1);
            active = true;
        } catch (Throwable t) {
            poison();
        }
    }

    public static synchronized void activateDev() {
        if (AuthConfig.isDevMode() || !AuthConfig.isDrmEnabled()) {
            aimScalar = 1.0f;
            renderScalar = 1.0f;
            active = true;
        }
    }

    public static void poison() {
        if (!AuthConfig.isDrmEnabled()) return;
        active = false;
        aimScalar = Float.NaN;
        renderScalar = 0.0f;
        Arrays.fill(sessionFingerprint, (byte) 0);
    }

    public static float getAimFactor() {
        if (!active) {
            if (AuthConfig.isDevMode() || !AuthConfig.isDrmEnabled()) return 1.0f;
            return 0.0f;
        }
        return aimScalar;
    }

    public static float getRenderFactor() {
        if (!active) {
            if (AuthConfig.isDevMode() || !AuthConfig.isDrmEnabled()) return 1.0f;
            return 0.0f;
        }
        return renderScalar;
    }

    public static boolean isEntangled() {
        return active;
    }
}
