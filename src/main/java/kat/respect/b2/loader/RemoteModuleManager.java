package kat.respect.b2.loader;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import kat.respect.b2.auth.AuthConfig;
import kat.respect.b2.auth.CryptoUtil;
import kat.respect.b2.auth.PinnedHttpClient;
import kat.respect.b2.auth.SessionStore;
import kat.respect.b2.module.Module;
import kat.respect.b2.module.ModuleManager;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.security.PublicKey;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Downloads the signed module manifest and the per-session encrypted module
 * jars, verifies, decrypts and loads them entirely in memory.
 *
 * Key handling: the per-session module key arrives inside the signed login
 * payload (the server derives it from its own master secret). The client
 * holds NO long-lived key material.
 *
 * Speed: all module downloads run in parallel (bounded pool), and every jar
 * is cached on disk encrypted under a session-bound key, so a restart with a
 * valid session skips the download phase entirely.
 *
 * Hygiene: decrypted byte arrays are zeroed once their classes are defined;
 * only the tiny per-account watermark strings stay resident for leak tracing.
 */
public final class RemoteModuleManager {
    public static final RemoteModuleManager INSTANCE = new RemoteModuleManager();

    private static final Gson GSON = new Gson();
    private static final int POOL_SIZE = 8;

    private final List<Module> loaded = new ArrayList<>();
    private ModuleClassLoader loader;

    private RemoteModuleManager() {
    }

    public List<Module> getLoaded() {
        return loaded;
    }

    // ------------------------------------------------------------------
    // Production path: manifest + encrypted jars from the auth server
    // ------------------------------------------------------------------

    public void load(SessionStore.Session session) throws Exception {
        HttpResponse<String> resp = PinnedHttpClient.get("/api/modules/manifest", session.token);
        if (resp.statusCode() != 200) {
            throw new IllegalStateException("manifest fetch failed: " + resp.statusCode());
        }
        JsonObject manifest = JsonParser.parseString(resp.body()).getAsJsonObject();
        verifyManifestSignature(manifest);

        JsonArray modules = manifest.getAsJsonArray("modules");
        byte[] sessionKey = Base64.getUrlDecoder().decode(session.moduleKeyB64);
        Path cacheDir = cacheDir();

        loader = new ModuleClassLoader(RemoteModuleManager.class.getClassLoader());

        // Fetch every jar in parallel; order is preserved for the define pass.
        List<byte[]> jars = new ArrayList<>();
        for (int i = 0; i < modules.size(); i++) jars.add(null);

        ExecutorService pool = Executors.newFixedThreadPool(
                Math.max(1, Math.min(POOL_SIZE, modules.size())), r -> {
                    Thread t = new Thread(r, "respect-mod-dl");
                    t.setDaemon(true);
                    return t;
                });
        try {
            List<CompletableFuture<Void>> jobs = new ArrayList<>();
            boolean[] fatal = new boolean[1];
            for (int i = 0; i < modules.size(); i++) {
                final int idx = i;
                JsonObject mod = modules.get(idx).getAsJsonObject();
                jobs.add(CompletableFuture.runAsync(() -> {
                    try {
                        jars.set(idx, fetchAndDecrypt(session, mod, sessionKey, cacheDir));
                    } catch (SecurityException e) {
                        // session revoked/expired mid-download: must not boot half-loaded
                        fatal[0] = true;
                        System.err.println("[respect] " + e.getMessage());
                    } catch (Exception e) {
                        System.err.println("[respect] module download failed " + mod.get("id") + ": " + e);
                    }
                }, pool));
            }
            for (CompletableFuture<Void> j : jobs) j.join();
            if (fatal[0]) {
                throw new SecurityException("session invalid during module download — re-authenticate");
            }
        } finally {
            pool.shutdown();
            try {
                pool.awaitTermination(5, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
            }
        }

        // pass 1: decrypt + define every class from every jar (already decrypted above)
        for (int i = 0; i < modules.size(); i++) {
            byte[] jar = jars.get(i);
            if (jar == null) continue;
            JsonObject mod = modules.get(i).getAsJsonObject();
            defineJar(jar);
            Arrays.fill(jar, (byte) 0);
            jars.set(i, null);
        }

        // pass 2: instantiate module mains (all classes are defined by now).
        // One broken module must never take down the whole client.
        for (JsonElement el : modules) {
            JsonObject mod = el.getAsJsonObject();
            instantiate(mod);
        }
    }

    private void instantiate(JsonObject mod) {
        String mainClass = mod.get("mainClass").getAsString();
        try {
            Class<?> clazz = Class.forName(mainClass, true, loader);
            Module instance = (Module) clazz.getDeclaredConstructor().newInstance();
            loaded.add(instance);
            ModuleManager.INSTANCE.register(instance);
        } catch (Throwable t) {
            System.err.println("[respect] failed to load module " + mod.get("id") + ": " + t);
            Throwable cause = t.getCause();
            int depth = 0;
            while (cause != null && depth < 4) {
                System.err.println("[respect]   caused by: " + cause);
                cause = cause.getCause();
                depth++;
            }
            if (t.getCause() != null) {
                for (StackTraceElement el : t.getCause().getStackTrace()) {
                    System.err.println("[respect]     at " + el);
                    break;
                }
            }
        }
    }

    private byte[] fetchAndDecrypt(SessionStore.Session session, JsonObject mod, byte[] sessionKey, Path cacheDir) throws Exception {
        String id = mod.get("id").getAsString();
        String expectedHash = mod.get("hash").getAsString();

        byte[] cached = readCache(sessionKey, id, cacheDir);
        if (cached != null) {
            byte[] stripped = RespectWatermark.strip(cached);
            String actualHash = Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(CryptoUtil.sha256(stripped));
            if (expectedHash.equals(actualHash)) {
                rememberWatermark(mod.get("jar").getAsString(), cached);
                return cached;
            }
            dropCache(sessionKey, id, cacheDir);
        }

        byte[] plain = downloadAndDecrypt(session, mod, sessionKey);
        byte[] stripped = RespectWatermark.strip(plain);
        String actualHash = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(CryptoUtil.sha256(stripped));
        if (!expectedHash.equals(actualHash)) {
            Arrays.fill(plain, (byte) 0);
            throw new SecurityException("hash mismatch for module " + id);
        }
        rememberWatermark(mod.get("jar").getAsString(), plain);
        writeCache(sessionKey, id, plain, cacheDir);
        return plain;
    }

    private byte[] downloadAndDecrypt(SessionStore.Session session, JsonObject mod, byte[] sessionKey) throws Exception {
        String id = mod.get("id").getAsString();
        HttpResponse<String> resp = PinnedHttpClient.get("/api/modules/download/" + id, session.token);
        if (resp.statusCode() == 401) {
            throw new SecurityException("session revoked or expired (401) while downloading " + id
                    + " — re-authenticate in the terminal");
        }
        if (resp.statusCode() != 200) {
            throw new IllegalStateException("module download failed: " + id + " -> " + resp.statusCode());
        }
        JsonObject blob = JsonParser.parseString(resp.body()).getAsJsonObject();

        byte[] iv = Base64.getUrlDecoder().decode(blob.get("iv").getAsString());
        byte[] ct = Base64.getUrlDecoder().decode(blob.get("ciphertext").getAsString());
        byte[] plain = CryptoUtil.aesGcmDecrypt(sessionKey, iv, ct);
        try {
            if (blob.has("hash") && !blob.get("hash").getAsString()
                    .equals(Base64.getUrlEncoder().withoutPadding()
                            .encodeToString(CryptoUtil.sha256(plain)))) {
                throw new SecurityException("transport hash mismatch for module " + id);
            }
            return plain;
        } catch (Exception e) {
            Arrays.fill(plain, (byte) 0);
            throw e;
        }
    }

    private void defineJar(byte[] jar) throws Exception {
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(jar))) {
            ZipEntry entry;
            byte[] buf = new byte[8192];
            while ((entry = zis.getNextEntry()) != null) {
                if (entry.isDirectory() || !entry.getName().endsWith(".class")) continue;
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                int n;
                while ((n = zis.read(buf)) != -1) out.write(buf, 0, n);
                String className = entry.getName().replace('/', '.').substring(0, entry.getName().length() - 6);
                loader.addClass(className, out.toByteArray());
            }
        }
    }

    // ------------------------------------------------------------------
    // Per-account watermark (leak tracing)
    // ------------------------------------------------------------------

    private void rememberWatermark(String jarName, byte[] plain) {
        String wm = RespectWatermark.extract(plain);
        if (wm != null) loader.addMark(jarName, wm);
    }

    // ------------------------------------------------------------------
    // Session-bound encrypted disk cache
    // ------------------------------------------------------------------

    private Path cacheDir() {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        Path base = mc.gameDirectory != null ? mc.gameDirectory.toPath() : Path.of(".");
        return base.resolve("respect").resolve("module-cache");
    }

    private byte[] cacheKey(byte[] sessionKey) {
        return CryptoUtil.hkdf(sessionKey, new byte[0], "respect:module-cache:v1".getBytes(StandardCharsets.UTF_8), 32);
    }

    private Path cacheFile(byte[] sessionKey, String id, Path cacheDir) {
        String name = CryptoUtil.sha256Hex(new String(sessionKey, StandardCharsets.ISO_8859_1) + ":" + id).substring(0, 32);
        return cacheDir.resolve(name + ".bin");
    }

    private void writeCache(byte[] sessionKey, String id, byte[] plain, Path cacheDir) {
        try {
            byte[] key = cacheKey(sessionKey);
            Path file = cacheFile(sessionKey, id, cacheDir);
            Files.createDirectories(file.getParent());
            Files.write(file, CryptoUtil.aesGcmEncrypt(key, plain));
            pruneCache(cacheDir);
        } catch (Exception ignored) {
        }
    }

    private byte[] readCache(byte[] sessionKey, String id, Path cacheDir) {
        try {
            Path file = cacheFile(sessionKey, id, cacheDir);
            if (!Files.exists(file)) return null;
            byte[] sealed = Files.readAllBytes(file);
            if (sealed.length < 12) return null;
            return CryptoUtil.aesGcmDecrypt(cacheKey(sessionKey),
                    Arrays.copyOfRange(sealed, 0, 12),
                    Arrays.copyOfRange(sealed, 12, sealed.length));
        } catch (Exception e) {
            return null;
        }
    }

    private void dropCache(byte[] sessionKey, String id, Path cacheDir) {
        try {
            Files.deleteIfExists(cacheFile(sessionKey, id, cacheDir));
        } catch (Exception ignored) {
        }
    }

    private void pruneCache(Path dir) {
        try {
            if (!Files.isDirectory(dir)) return;
            long cutoff = System.currentTimeMillis() - 7L * 24 * 3600_000;
            try (var stream = Files.list(dir)) {
                for (Path f : (Iterable<Path>) stream::iterator) {
                    try {
                        FileTime t = Files.getLastModifiedTime(f);
                        if (t.toMillis() < cutoff) Files.deleteIfExists(f);
                    } catch (Exception ignored) {
                    }
                }
            }
        } catch (Exception ignored) {
        }
    }

    // ------------------------------------------------------------------
    // Manifest signature verification (canonical format shared with server)
    // ------------------------------------------------------------------

    private void verifyManifestSignature(JsonObject manifest) throws Exception {
        String pinned = AuthConfig.getServerPubkeyB64();
        if (pinned == null || pinned.isBlank()) return; // dev

        JsonObject body = new JsonObject();
        body.addProperty("version", manifest.get("version").getAsInt());
        body.addProperty("issuedAt", manifest.get("issuedAt").getAsLong());
        body.add("modules", manifest.getAsJsonArray("modules"));

        List<String> blocks = new ArrayList<>();
        for (JsonElement el : body.getAsJsonArray("modules")) {
            JsonObject m = el.getAsJsonObject();
            blocks.add(String.join("\n",
                    m.get("id").getAsString(),
                    m.get("name").getAsString(),
                    m.get("mainClass").getAsString(),
                    m.get("jar").getAsString(),
                    m.get("hash").getAsString(),
                    String.valueOf(m.get("size").getAsLong())));
        }
        String canonical = String.join("\n",
                String.valueOf(body.get("version").getAsInt()),
                String.valueOf(body.get("issuedAt").getAsLong()),
                String.join("\n--\n", blocks));

        PublicKey pk = CryptoUtil.ed25519PublicKey(Base64.getUrlDecoder().decode(pinned));
        byte[] sig = Base64.getUrlDecoder().decode(manifest.get("signature").getAsString());
        if (!CryptoUtil.verifyEd25519(pk, canonical.getBytes(StandardCharsets.UTF_8), sig)) {
            throw new SecurityException("manifest signature verification failed");
        }
    }

    // ------------------------------------------------------------------
    // Dev path: plaintext module jars + manifest from the gradle build dir
    // (compiled out of production jars — IS_DEV is a build-time constant)
    // ------------------------------------------------------------------

    public void loadDev() throws Exception {
        Path dir = resolveDevModulesDir();
        Path manifestFile = dir.resolve("manifest.json");
        if (!Files.exists(manifestFile)) {
            throw new IllegalStateException("dev modules missing at " + dir
                    + " — run ./gradlew packageModules");
        }
        JsonArray modules = JsonParser.parseString(Files.readString(manifestFile)).getAsJsonArray();

        loader = new ModuleClassLoader(RemoteModuleManager.class.getClassLoader());
        for (JsonElement el : modules) {
            JsonObject mod = el.getAsJsonObject();
            Path jar = dir.resolve(mod.get("jar").getAsString());
            try (var in = Files.newInputStream(jar)) {
                defineJar(in.readAllBytes());
            }
        }
        for (JsonElement el : modules) {
            JsonObject mod = el.getAsJsonObject();
            instantiate(mod);
        }
    }

    /**
     * Finds modules/build/libs regardless of the runClient working directory.
     * In loom dev the classes live in <project>/build/classes/java/main, so
     * the project root is three levels up; fall back to the CWD and its parent.
     */
    private Path resolveDevModulesDir() {
        java.util.List<Path> candidates = new ArrayList<>();
        try {
            Path classes = Path.of(RemoteModuleManager.class.getProtectionDomain()
                    .getCodeSource().getLocation().toURI());
            candidates.add(classes.getParent().getParent().getParent().resolve("modules/build/libs"));
            candidates.add(classes.getParent().getParent().resolve("modules/build/libs"));
        } catch (Exception ignored) {
        }
        candidates.add(Path.of("modules", "build", "libs"));
        candidates.add(Path.of("..", "modules", "build", "libs"));
        for (Path c : candidates) {
            try {
                if (Files.exists(c.resolve("manifest.json"))) return c.toAbsolutePath().normalize();
            } catch (Exception ignored) {
            }
        }
        return candidates.get(0).toAbsolutePath().normalize();
    }

    /** Disables everything (kick/ban/lock). */
    public void lockAll() {
        for (Module mod : loaded) {
            if (mod.isEnabled()) mod.setEnabled(false);
        }
    }

    /** Loads a fresh module set after a re-login. */
    public void reset() {
        ModuleManager.INSTANCE.clear();
        loaded.clear();
        if (loader != null) {
            loader.wipePending();
        }
        loader = null;
    }
}
