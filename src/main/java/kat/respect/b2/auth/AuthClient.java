package kat.respect.b2.auth;

import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.PublicKey;
import java.util.Base64;

/**
 * Shared login routine used by both the standalone auth terminal and the
 * in-game auth screen.
 */
public final class AuthClient {

    /** Sentinel error for a 404 pending claim: keep polling. */
    public static final String PENDING_WAIT = "WAITING";

    public static final class LoginResult {
        public final SessionStore.Session session;
        public final String error;

        LoginResult(SessionStore.Session s, String e) {
            session = s;
            error = e;
        }
    }

    public static LoginResult login(String username, String password, String hwid) {
        try {
            String body = "{\"username\":\"" + jsonEscape(username) + "\",\"password\":\""
                    + jsonEscape(password) + "\",\"hwid\":\"" + jsonEscape(hwid)
                    + "\",\"jarHash\":\"" + SelfIntegrity.jarHash()
                    + "\",\"clientVersion\":\"b2.0\"}";

            HttpResponse<String> resp = PinnedHttpClient.post("/api/auth/login", body, null);
            String raw = resp.body();
            if (resp.statusCode() != 200) {
                String code = JsonMini.strVal(raw, "error");
                String msg = JsonMini.strVal(raw, "message");
                return new LoginResult(null, friendly(code == null ? "UNKNOWN" : code,
                        msg == null ? raw : msg));
            }
            return parseSession(raw);
        } catch (Exception e) {
            return new LoginResult(null, "could not reach the auth server (" + e.getClass().getSimpleName() + ")");
        }
    }

    /**
     * One-shot claim of a Discord-authorized launch. Returns the session when
     * the bot authorized this machine, PENDING_WAIT while nothing is queued,
     * or a failure message.
     */
    public static LoginResult pending(String hwid) {
        try {
            HttpResponse<String> resp = PinnedHttpClient.get(
                    "/api/auth/pending?hwid=" + java.net.URLEncoder.encode(hwid, StandardCharsets.UTF_8)
                            + "&jar=" + SelfIntegrity.jarHash(), null);
            if (resp.statusCode() == 200) return parseSession(resp.body());
            if (resp.statusCode() == 404) return new LoginResult(null, PENDING_WAIT);
            return new LoginResult(null, "authorization check failed (" + resp.statusCode() + ")");
        } catch (Exception e) {
            return new LoginResult(null, "could not reach the auth server (" + e.getClass().getSimpleName() + ")");
        }
    }

    /** Uploads a config to the cloud, tied to the current session's account.
     *  Returns the share code, or a message prefixed with "ERR:" on failure. */
    public static String uploadConfig(String name, String content) {
        SessionStore.Session s = AuthManager.INSTANCE.getSession();
        if (s == null) return "ERR:not authenticated";
        try {
            String body = "{\"name\":\"" + jsonEscape(name) + "\",\"content\":\"" + jsonEscape(content) + "\"}";
            HttpResponse<String> resp = PinnedHttpClient.post("/api/configs", body, s.token);
            if (resp.statusCode() != 200) {
                String msg = JsonMini.strVal(resp.body(), "message");
                return "ERR:" + (msg == null || msg.isEmpty() ? "upload failed (" + resp.statusCode() + ")" : msg);
            }
            return JsonMini.strVal(resp.body(), "shareCode");
        } catch (Exception e) {
            return "ERR:could not reach the auth server (" + e.getClass().getSimpleName() + ")";
        }
    }

    /** Fetches a shared config by code. Returns {name, content} or null on failure. */
    public static String[] importConfig(String code) {
        SessionStore.Session s = AuthManager.INSTANCE.getSession();
        if (s == null) return null;
        try {
            HttpResponse<String> resp = PinnedHttpClient.get(
                    "/api/configs/code/" + java.net.URLEncoder.encode(code.trim().toUpperCase(), StandardCharsets.UTF_8),
                    s.token);
            if (resp.statusCode() != 200) return null;
            String name = JsonMini.strVal(resp.body(), "name");
            String content = JsonMini.strVal(resp.body(), "content");
            if (name == null || content == null) return null;
            return new String[] { name, content };
        } catch (Exception e) {
            return null;
        }
    }

    /** Parses + verifies a signed login/pending response into a session. */
    private static LoginResult parseSession(String raw) {
        String signature = JsonMini.strVal(raw, "signature");
        String pubkeyB64 = JsonMini.strVal(raw, "publicKey");
        if (signature == null || pubkeyB64 == null) {
            return new LoginResult(null, "malformed server response");
        }

        // verify the server identity when a public key is pinned in the build
        String pinned = AuthConfig.getServerPubkeyB64();
        if (pinned != null && !pinned.isBlank()) {
            if (!pubkeyB64.equals(pinned)) {
                return new LoginResult(null, "server identity mismatch (pubkey)");
            }
            String canonical = canonicalLogin(raw, pubkeyB64);
            PublicKey pk = CryptoUtil.ed25519PublicKey(
                    Base64.getUrlDecoder().decode(pubkeyB64));
            if (!CryptoUtil.verifyEd25519(pk, canonical.getBytes(StandardCharsets.UTF_8),
                    Base64.getUrlDecoder().decode(signature))) {
                return new LoginResult(null, "server signature verification failed");
            }
        }

        SessionStore.Session s = new SessionStore.Session();
        s.token = JsonMini.strVal(raw, "token");
        s.hwidHash = JsonMini.strVal(raw, "hwidHash");
        s.keyId = JsonMini.strVal(raw, "keyId");
        s.plan = JsonMini.strVal(raw, "plan");
        s.issuedAt = JsonMini.longVal(raw, "issuedAt");
        s.expiresAt = JsonMini.longVal(raw, "expiresAt");
        s.heartbeatSeconds = JsonMini.longVal(raw, "heartbeatSeconds");
        s.offlineGraceHours = JsonMini.longVal(raw, "offlineGraceHours");
        s.serverPubkeyB64 = pubkeyB64;
        s.moduleKeyB64 = JsonMini.strVal(raw, "moduleKey");
        if (s.token == null || s.hwidHash == null || s.moduleKeyB64 == null) {
            return new LoginResult(null, "malformed server response");
        }
        return new LoginResult(s, null);
    }

    /** Must match the server's canonical signing string exactly. */
    private static String canonicalLogin(String raw, String publicKey) {
        return String.join("\n",
                JsonMini.strVal(raw, "token"),
                JsonMini.strVal(raw, "hwidHash"),
                JsonMini.strVal(raw, "keyId"),
                JsonMini.strVal(raw, "plan"),
                String.valueOf(JsonMini.longVal(raw, "expiresAt")),
                String.valueOf(JsonMini.longVal(raw, "issuedAt")),
                String.valueOf(JsonMini.longVal(raw, "heartbeatSeconds")),
                String.valueOf(JsonMini.longVal(raw, "offlineGraceHours")),
                JsonMini.strVal(raw, "moduleKey"),
                publicKey);
    }

    public static String friendly(String code, String msg) {
        switch (code) {
            case "INVALID_CREDENTIALS":
                return "invalid username or password";
            case "REVOKED":
                return "this license has been revoked";
            case "EXPIRED":
                return "this license has expired — grab a new key and run /renew in the discord (no admin needed)";
            case "UNCLAIMED":
                return "key not claimed — run /register <key> in the discord first";
            case "HWID_MISMATCH":
                return "this account is bound to another machine — ask an admin for an hwid reset";
            case "HWID_BOUND":
                return "this machine is already bound to a different account";
            case "BANNED":
                return "you are banned: " + msg;
            case "TAMPERED":
                return "this jar is not the official build — download it again from the discord";
            case "RATE_LIMITED":
                return "too many attempts — wait a few minutes";
            default:
                return msg == null || msg.isEmpty() ? code : msg;
        }
    }

    private static String jsonEscape(String s) {
        StringBuilder sb = new StringBuilder();
        for (char c : s.toCharArray()) {
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        return sb.toString();
    }

    private AuthClient() {
    }
}
