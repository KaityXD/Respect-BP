package kat.respect.b2.auth;

import kat.respect.b2.config.ConfigManager;
import kat.respect.b2.loader.RemoteModuleManager;
import kat.respect.b2.util.ChatUtils;
import net.minecraft.client.Minecraft;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.PublicKey;
import java.util.Base64;

public final class AuthManager {
    public static final AuthManager INSTANCE = new AuthManager();

    private volatile SessionStore.Session session;

    private AuthManager() {
    }

    public SessionStore.Session getSession() {
        return session;
    }

    public Path sessionFile() {
        Path base = Minecraft.getInstance().gameDirectory != null
                ? Minecraft.getInstance().gameDirectory.toPath().resolve("respect")
                : Path.of("respect");
        return base.resolve("session.bin");
    }

    public void begin() {
        String hwid = Hwid.get();
        System.out.println("[respect] ============================================");
        System.out.println("[respect]  your hwid: " + hwid);
        System.out.println("[respect] ============================================");
        System.err.println("[respect]  your hwid: " + hwid);

        if (AuthConfig.isDevMode()) {
            AuthGate.setState(AuthGate.State.DEV);
            EntanglementCore.activateDev();
            Thread t = new Thread(() -> {
                try {
                    if (AuthConfig.isSelfContained()) {
                        RemoteModuleManager.INSTANCE.loadBundled();
                    } else {
                        RemoteModuleManager.INSTANCE.loadDev();
                    }
                    ConfigManager.getInstance().loadDefault();
                } catch (Exception e) {
                    System.err.println("[respect] module load failed: " + e);
                    System.err.println("[respect] run ./gradlew packageModules first");
                    ChatUtils.error("Respect: modules failed to load — run ./gradlew packageModules");
                }
            }, "respect-dev");
            t.setDaemon(true);
            t.start();
            return;
        }

        AuthGate.setState(AuthGate.State.WAITING);
        gate("boot");
    }

    private void gate(String reason) {
        SessionStore.Session restored;
        try {
            restored = restoreSession();
        } catch (Exception e) {
            restored = null;
        }
        if (restored != null) return;

        System.err.println("[respect] no valid session — starting auth");
        System.err.println("[respect] ============================================");
        System.err.println("[respect]  your hwid: " + Hwid.get());
        System.err.println("[respect] ============================================");
        System.err.println("[respect] to unlock: run /login in the discord server and paste this hwid");
        Process terminal = openAuthTerminal();

        if (terminal == null) {
            System.err.println("[respect] no terminal emulator — polling for discord authorization…");
        }

        Path file = sessionFile();
        long lastHint = 0;
        long lastPoll = 0;
        while (true) {
            try {
                Thread.sleep(300);

                if (terminal != null) {
                    SessionStore.Session s = SessionStore.load(file);
                    if (s != null && s.expiresAt > System.currentTimeMillis()) {
                        if (applySession(s)) {
                            terminal.destroy();
                            return;
                        }
                        SessionStore.clear(file);
                        continue;
                    }
                    long now = System.currentTimeMillis();
                    if (now - lastHint > 15_000) {
                        lastHint = now;
                        System.err.println("[respect] waiting for authentication in the terminal window…");
                    }
                    if (!terminal.isAlive()) {
                        System.err.println("[respect] auth terminal closed without a session — exiting");
                        ChatUtils.error("Respect: auth terminal closed — client will not run without auth");
                        System.exit(1);
                    }
                }

                if (terminal == null) {
                    long now = System.currentTimeMillis();
                    if (now - lastPoll > 2_000) {
                        lastPoll = now;
                        AuthClient.LoginResult r = AuthClient.pending(Hwid.get());
                        if (r.session != null) {
                            SessionStore.save(file, r.session);
                            if (applySession(r.session)) return;
                            continue;
                        }
                        if (now - lastHint > 15_000) {
                            lastHint = now;
                            System.err.println("[respect] waiting for discord authorization… (run /login, hwid: " + Hwid.get() + ")");
                        }
                        if (!AuthClient.PENDING_WAIT.equals(r.error)) {
                            System.err.println("[respect] authorization check: " + r.error);
                        }
                    }
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                System.exit(1);
                return;
            } catch (Exception e) {
                System.err.println("[respect] gate error: " + e);
            }
        }
    }

    private boolean applySession(SessionStore.Session s) {
        try {
            session = s;
            EntanglementCore.activate(s);
            AuthGate.setState(AuthGate.State.AUTHED);
            RemoteModuleManager.INSTANCE.load(s);
            ConfigManager.getInstance().loadDefault();
            ChatUtils.info("Respect b2.0 — authenticated as " + s.plan);
            startHeartbeat();
            return true;
        } catch (Exception e) {
            System.err.println("[respect] session apply failed: " + e);
            EntanglementCore.poison();
            SessionStore.clear(sessionFile());
            RemoteModuleManager.INSTANCE.reset();
            session = null;
            AuthGate.setState(AuthGate.State.WAITING);
            return false;
        }
    }

    private SessionStore.Session restoreSession() {
        SessionStore.Session s = SessionStore.load(sessionFile());
        if (s == null || s.expiresAt <= System.currentTimeMillis()) return null;
        if (AuthConfig.isDebuggerAttached()) {
            SessionStore.clear(sessionFile());
            return null;
        }
        if (applySession(s)) return s;
        return null;
    }

    private Process openAuthTerminal() {
        try {
            Path file = sessionFile();
            Path jar = Path.of(AuthManager.class.getProtectionDomain()
                    .getCodeSource().getLocation().toURI());
            if (!Files.isRegularFile(jar)) jar = null;
            String cmd = TerminalLauncher.buildJavaCommand(file, jar);
            return TerminalLauncher.open(file, cmd);
        } catch (Exception e) {
            System.err.println("[respect] could not open auth terminal: " + e);
            return null;
        }
    }

    private void startHeartbeat() {
        Thread t = new Thread(this::heartbeatLoop, "respect-heartbeat");
        t.setDaemon(true);
        t.start();
    }

    private void heartbeatLoop() {
        long offlineSince = 0;
        while (session != null) {
            SessionStore.Session s = session;
            long intervalMs = Math.max(15, s.heartbeatSeconds) * 1000;
            try {
                Thread.sleep(intervalMs);
                String body = "{}";
                var resp = PinnedHttpClient.post("/api/auth/heartbeat", body, s.token);
                if (resp.statusCode() == 200) {
                    offlineSince = 0;
                    com.google.gson.JsonObject obj =
                            com.google.gson.JsonParser.parseString(resp.body()).getAsJsonObject();
                    if (!verifyHeartbeat(obj, s)) {
                        System.err.println("[respect] heartbeat signature invalid");
                        kick("BAD_SIGNATURE");
                        return;
                    }
                    if (obj.has("expiresAt")) {
                        s.expiresAt = obj.get("expiresAt").getAsLong();
                        SessionStore.save(sessionFile(), s);
                    }
                    continue;
                }
                String code = parseCode(resp.body());
                System.err.println("[respect] heartbeat rejected: " + code);
                kick(code);
                return;
            } catch (Exception e) {

                long graceMs = s.offlineGraceHours * 3600_000;
                if (offlineSince == 0) offlineSince = System.currentTimeMillis();
                if (System.currentTimeMillis() - offlineSince > graceMs) {
                    System.err.println("[respect] offline grace expired — locking");
                    kick("OFFLINE_GRACE");
                    return;
                }
            }
        }
    }

    private String parseCode(String body) {
        try {
            com.google.gson.JsonObject obj = com.google.gson.JsonParser.parseString(body).getAsJsonObject();
            return obj.has("error") ? obj.get("error").getAsString() : "UNKNOWN";
        } catch (Exception e) {
            return "UNKNOWN";
        }
    }

    private boolean verifyHeartbeat(com.google.gson.JsonObject obj, SessionStore.Session s) {
        String pinned = AuthConfig.getServerPubkeyB64();
        if (pinned == null || pinned.isBlank()) return true;
        try {
            String signature = obj.has("signature") ? obj.get("signature").getAsString() : null;
            String pubkey = obj.has("publicKey") ? obj.get("publicKey").getAsString() : null;
            if (signature == null || pubkey == null || !pubkey.equals(pinned)) return false;
            String canonical = String.join("\n",
                    String.valueOf(obj.get("expiresAt").getAsLong()),
                    String.valueOf(obj.get("heartbeatSeconds").getAsLong()),
                    String.valueOf(obj.get("issuedAt").getAsLong()),
                    pubkey);
            PublicKey pk = CryptoUtil.ed25519PublicKey(
                    Base64.getUrlDecoder().decode(pubkey));
            return CryptoUtil.verifyEd25519(pk, canonical.getBytes(StandardCharsets.UTF_8),
                    Base64.getUrlDecoder().decode(signature));
        } catch (Exception e) {
            return false;
        }
    }

    private void kick(String reason) {
        EntanglementCore.poison();
        AuthGate.lock(reason);
        RemoteModuleManager.INSTANCE.lockAll();
        SessionStore.clear(sessionFile());
        session = null;
        ChatUtils.error("Respect: session ended (" + reason + ") — re-authenticate in the terminal");
        System.err.println("[respect] session kicked (" + reason + ") — re-authenticating");

        gate("kick");
    }
}
