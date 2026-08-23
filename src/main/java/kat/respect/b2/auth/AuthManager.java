package kat.respect.b2.auth;

import kat.respect.b2.config.ConfigManager;
import kat.respect.b2.loader.RemoteModuleManager;
import kat.respect.b2.util.ChatUtils;
import net.minecraft.client.Minecraft;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.PublicKey;
import java.time.Duration;
import java.util.Base64;

/**
 * Orchestrates the whole lifecycle:
 *
 *   waiting → (terminal login) → authed → [modules load] → heartbeat loop
 *   heartbeat failure/kick → locked → (terminal re-login) → authed → ...
 *
 * The gate is HARD: without a valid session the client never boots. The auth
 * terminal is the only way in — no in-game fallback. Closing the terminal
 * without authenticating kills the game.
 *
 * Dev environments skip auth entirely and load plaintext module jars.
 */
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

    /**
     * BLOCKS the calling (client init) thread until the client is
     * authenticated. If no valid session can be established the JVM exits —
     * Minecraft simply does not run without auth.
     */
    public void begin() {
        String hwid = Hwid.get();
        System.out.println("[respect] ============================================");
        System.out.println("[respect]  your hwid: " + hwid);
        System.out.println("[respect] ============================================");
        System.err.println("[respect]  your hwid: " + hwid);

        if (AuthConfig.isDevMode()) {
            AuthGate.setState(AuthGate.State.DEV);
            Thread t = new Thread(() -> {
                try {
                    RemoteModuleManager.INSTANCE.loadDev();
                    ConfigManager.getInstance().loadDefault();
                } catch (Exception e) {
                    System.err.println("[respect] dev module load failed: " + e);
                    System.err.println("[respect] run ./gradlew packageModules first");
                    ChatUtils.error("Respect dev: modules failed to load — run ./gradlew packageModules");
                }
            }, "respect-dev");
            t.setDaemon(true);
            t.start();
            return;
        }

        AuthGate.setState(AuthGate.State.WAITING);
        gate("boot");
    }

    /**
     * Daemon that watches for debuggers/agents appearing AFTER auth (attach
     * tools, hotswap agents). Detection locks the session: modules disable
     * and the user must re-authenticate.
     */
    private void startIntegrityWatch() {
        Thread t = new Thread(() -> {
            while (true) {
                try {
                    Thread.sleep(5_000);
                } catch (InterruptedException e) {
                    return;
                }
                if (session == null) continue;
                if (AuthConfig.isDebuggerAttached()) {
                    System.err.println("[respect] debugger/agent detected — locking session");
                    kick("DEBUGGER_DETECTED");
                    return;
                }
            }
        }, "respect-integrity");
        t.setDaemon(true);
        t.start();
    }

    /**
     * Blocking authentication gate. Runs on whatever thread calls it (boot:
     * the client init thread, before the game window even opens; kick: the
     * heartbeat thread).
     *
     * Path 1: spawn the auth terminal (preferred).
     * Path 2: no terminal emulator available — the HWID is printed to the
     *         client console; the user authorizes it via the Discord bot's
     *         /login and the client polls /api/auth/pending until approved.
     * Either path ending without a session kills the process.
     */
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
                Thread.sleep(100);

                // --- path 1: terminal writes session.bin ---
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

                // --- path 2: discord /login authorization (console) ---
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

    /** Authenticates and boots the module pipeline. False = must keep waiting. */
    private boolean applySession(SessionStore.Session s) {
        try {
            session = s;
            AuthGate.setState(AuthGate.State.AUTHED);
            RemoteModuleManager.INSTANCE.load(s);
            ConfigManager.getInstance().loadDefault();
            ChatUtils.info("Respect b2.0 — authenticated as " + s.plan);
            startHeartbeat();
            return true;
        } catch (Exception e) {
            System.err.println("[respect] session apply failed: " + e);
            SessionStore.clear(sessionFile());
            RemoteModuleManager.INSTANCE.reset();
            session = null;
            AuthGate.setState(AuthGate.State.WAITING);
            return false;
        }
    }

    /**
     * True when a still-valid session from a previous run restores cleanly.
     * Returns the session, or null to force a terminal login.
     */
    private SessionStore.Session restoreSession() {
        SessionStore.Session s = SessionStore.load(sessionFile());
        if (s == null || s.expiresAt <= System.currentTimeMillis()) return null;
        if (applySession(s)) return s;
        return null;
    }

    /**
     * Opens the auth terminal in a new window and returns its process.
     * Returns null when no terminal emulator could be spawned.
     */
    private Process openAuthTerminal() {
        try {
            Path file = sessionFile();
            Path jar = AuthConfig.getJarPath();
            if (jar != null && !Files.isRegularFile(jar)) jar = null;
            String cmd = TerminalLauncher.buildJavaCommand(file, jar);
            return TerminalLauncher.open(file, cmd);
        } catch (Exception e) {
            System.err.println("[respect] could not open auth terminal: " + e);
            return null;
        }
    }

    // ------------------------------------------------------------------
    // Heartbeat
    // ------------------------------------------------------------------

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
                // Jitter ±2.5s so the heartbeat never lines up with the client's
                // 60s config autosave or any other periodic work on the game thread.
                long jitterMs = (long) (Math.random() * 5_000) - 2_500;
                Thread.sleep(Math.max(1_000, intervalMs + jitterMs));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }

            String body = "{}";
            try {
                var resp = PinnedHttpClient.post("/api/auth/heartbeat", body, s.token, Duration.ofSeconds(5));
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
                        long newExpiry = obj.get("expiresAt").getAsLong();
                        if (newExpiry != s.expiresAt) {
                            s.expiresAt = newExpiry;
                            SessionStore.save(sessionFile(), s);
                        }
                    }
                    continue;
                }
                // Only a genuine 401 from the auth server (RESET/BANNED/REVOKED/
                // EXPIRED/INVALID_TOKEN) kills the session. Anything else — a
                // Cloudflare 502/504 error page while the tunnel flaps, any 5xx,
                // 429, or garbage body — is transient: the game keeps running
                // and the next heartbeat retries. This is what used to lock the
                // whole client (modules off + re-auth terminal) on a bad day.
                String code = parseCode(resp.body());
                if (resp.statusCode() == 401) {
                    System.err.println("[respect] heartbeat rejected: " + code);
                    kick(code);
                    return;
                }
                System.err.println("[respect] heartbeat transient failure: HTTP "
                        + resp.statusCode() + " (" + code + ") — keeping session");
            } catch (Exception e) {
                // server unreachable — fall through to the grace check
                System.err.println("[respect] heartbeat request failed: " + e.getClass().getSimpleName());
            }

            // transient failure or unreachable: count toward the offline grace,
            // then lock only when the grace window is genuinely exhausted
            long graceMs = s.offlineGraceHours * 3600_000;
            if (offlineSince == 0) offlineSince = System.currentTimeMillis();
            if (System.currentTimeMillis() - offlineSince > graceMs) {
                System.err.println("[respect] offline grace expired — locking");
                kick("OFFLINE_GRACE");
                return;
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

    /**
     * Verifies the heartbeat response's Ed25519 signature (same canonical
     * format as the server). Skipped in dev builds where no public key is
     * pinned; in prod a missing/bad signature is fatal.
     */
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
        AuthGate.lock(reason);
        RemoteModuleManager.INSTANCE.lockAll();
        SessionStore.clear(sessionFile());
        session = null;
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && !mc.isSameThread()) {
            // kick can run on the heartbeat thread — never touch the client
            // from off the game thread, or the game can stall/crash.
            mc.execute(() -> ChatUtils.error("Respect: session ended (" + reason + ") — re-authenticate in the terminal"));
        } else {
            ChatUtils.error("Respect: session ended (" + reason + ") — re-authenticate in the terminal");
        }
        System.err.println("[respect] session kicked (" + reason + ") — re-authenticating");

        gate("kick");
    }
}
