package kat.respect.b2.auth;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The session blob on disk is encrypted with a key derived from the machine
 * HWID + an embedded salt, so copying the blob to another PC yields garbage
 * and forces a real login.
 *
 * Dependency-free (no Gson): this runs in the standalone auth terminal too.
 */
public final class SessionStore {

    public static final class Session {
        public String token;
        public String hwidHash;
        public String keyId;
        public String plan;
        public long issuedAt;
        public long expiresAt;
        public long heartbeatSeconds;
        public long offlineGraceHours;
        public String serverPubkeyB64;
        /** Per-session module decryption key (base64url), issued in the signed
         *  login payload. The client holds no long-lived master key. */
        public String moduleKeyB64;
    }

    public static byte[] localKey(String hwid) {
        byte[] salt = AuthConfig.getSessionSalt().getBytes(StandardCharsets.UTF_8);
        byte[] ikm = CryptoUtil.sha256(hwid + ":" + AuthConfig.getSessionSalt());
        return CryptoUtil.hkdf(ikm, salt, "respect-session-blob-v1".getBytes(StandardCharsets.UTF_8), 32);
    }

    public static synchronized void save(Path file, Session session) {
        try {
            byte[] key = localKey(Hwid.get());
            byte[] plain = serialize(session).getBytes(StandardCharsets.UTF_8);
            byte[] sealed = CryptoUtil.aesGcmEncrypt(key, plain);
            if (file.getParent() != null) Files.createDirectories(file.getParent());
            Files.write(file, sealed);
            try {
                Files.setPosixFilePermissions(file, java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"));
            } catch (UnsupportedOperationException ignored) {
            }
        } catch (Exception ignored) {
        }
    }

    public static synchronized Session load(Path file) {
        try {
            if (!Files.exists(file)) return null;
            byte[] key = localKey(Hwid.get());
            byte[] sealed = Files.readAllBytes(file);
            byte[] plain = CryptoUtil.aesGcmDecrypt(key,
                    java.util.Arrays.copyOfRange(sealed, 0, 12),
                    java.util.Arrays.copyOfRange(sealed, 12, sealed.length));
            return deserialize(new String(plain, StandardCharsets.UTF_8));
        } catch (Exception e) {
            return null;
        }
    }

    public static synchronized void clear(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (Exception ignored) {
        }
    }

    // ---- flat JSON (no Gson) ----

    static String serialize(Session s) {
        StringBuilder sb = new StringBuilder("{");
        put(sb, "token", s.token, true);
        put(sb, "hwidHash", s.hwidHash, false);
        put(sb, "keyId", s.keyId, false);
        put(sb, "plan", s.plan, false);
        putLong(sb, "issuedAt", s.issuedAt);
        putLong(sb, "expiresAt", s.expiresAt);
        putLong(sb, "heartbeatSeconds", s.heartbeatSeconds);
        putLong(sb, "offlineGraceHours", s.offlineGraceHours);
        put(sb, "serverPubkeyB64", s.serverPubkeyB64, false);
        put(sb, "moduleKeyB64", s.moduleKeyB64, false);
        sb.append("}");
        return sb.toString();
    }

    private static void put(StringBuilder sb, String key, String value, boolean first) {
        if (!first) sb.append(',');
        sb.append('"').append(key).append("\":");
        if (value == null) {
            sb.append("null");
        } else {
            sb.append('"').append(value.replace("\\", "\\\\").replace("\"", "\\\"")).append('"');
        }
    }

    private static void putLong(StringBuilder sb, String key, long value) {
        sb.append(",\"").append(key).append("\":").append(value);
    }

    static Session deserialize(String json) {
        Session s = new Session();
        s.token = JsonMini.strVal(json, "token");
        s.hwidHash = JsonMini.strVal(json, "hwidHash");
        s.keyId = JsonMini.strVal(json, "keyId");
        s.plan = JsonMini.strVal(json, "plan");
        if (s.plan == null) s.plan = "Standard";
        s.issuedAt = JsonMini.longVal(json, "issuedAt");
        s.expiresAt = JsonMini.longVal(json, "expiresAt");
        s.heartbeatSeconds = JsonMini.longVal(json, "heartbeatSeconds");
        if (s.heartbeatSeconds == 0) s.heartbeatSeconds = 60;
        s.offlineGraceHours = JsonMini.longVal(json, "offlineGraceHours");
        if (s.offlineGraceHours == 0) s.offlineGraceHours = 48;
        s.serverPubkeyB64 = JsonMini.strVal(json, "serverPubkeyB64");
        s.moduleKeyB64 = JsonMini.strVal(json, "moduleKeyB64");
        if (s.token == null || s.hwidHash == null || s.moduleKeyB64 == null) return null;
        return s;
    }

    private SessionStore() {
    }
}
