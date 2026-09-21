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
import java.io.InputStream;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.PublicKey;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public final class RemoteModuleManager {
    public static final RemoteModuleManager INSTANCE = new RemoteModuleManager();

    private static final Gson GSON = new Gson();

    private final List<Module> loaded = new ArrayList<>();
    private ModuleClassLoader loader;

    private RemoteModuleManager() {
    }

    public List<Module> getLoaded() {
        return loaded;
    }

    public void load(SessionStore.Session session) throws Exception {
        HttpResponse<String> resp = PinnedHttpClient.get("/api/modules/manifest", session.token);
        if (resp.statusCode() != 200) {
            throw new IllegalStateException("manifest fetch failed: " + resp.statusCode());
        }
        JsonObject manifest = JsonParser.parseString(resp.body()).getAsJsonObject();
        verifyManifestSignature(manifest);

        JsonArray modules = manifest.getAsJsonArray("modules");
        byte[] masterKey = Base64.getUrlDecoder().decode(AuthConfig.getModuleMasterKeyB64());
        byte[] sessionKey = CryptoUtil.hkdf(
                masterKey,
                CryptoUtil.sha256("hwid:" + session.hwidHash),
                ("respect:modules:" + session.token).getBytes(StandardCharsets.UTF_8),
                32);

        loader = new ModuleClassLoader(RemoteModuleManager.class.getClassLoader());

        int threadCount = Math.max(1, Math.min(8, modules.size()));
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(
                threadCount,
                r -> {
                    Thread t = new Thread(r, "respect-module-downloader");
                    t.setDaemon(true);
                    return t;
                });

        try {
            List<java.util.concurrent.CompletableFuture<byte[]>> futures = new ArrayList<>();
            for (JsonElement el : modules) {
                JsonObject mod = el.getAsJsonObject();
                futures.add(java.util.concurrent.CompletableFuture.supplyAsync(() -> {
                    try {
                        return fetchAndDecrypt(session.token, mod, sessionKey);
                    } catch (Exception e) {
                        throw new java.util.concurrent.CompletionException(e);
                    }
                }, pool));
            }

            for (int i = 0; i < modules.size(); i++) {
                byte[] jar;
                try {
                    jar = futures.get(i).join();
                } catch (java.util.concurrent.CompletionException ce) {
                    if (ce.getCause() instanceof Exception ex) throw ex;
                    throw ce;
                }
                defineJar(jar);
                kat.respect.b2.auth.DrmProtection.wipe(jar);
            }
        } finally {
            pool.shutdown();
            kat.respect.b2.auth.DrmProtection.wipe(masterKey);
            kat.respect.b2.auth.DrmProtection.wipe(sessionKey);
        }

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
            Throwable cause = (t instanceof java.lang.reflect.InvocationTargetException && t.getCause() != null) ? t.getCause() : t;
            System.err.println("[respect] failed to load module " + mod.get("id") + ": " + cause);
            cause.printStackTrace();
        }
    }

    private byte[] fetchAndDecrypt(String token, JsonObject mod, byte[] sessionKey) throws Exception {
        String id = mod.get("id").getAsString();
        HttpResponse<String> resp = PinnedHttpClient.get("/api/modules/download/" + id, token);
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

        byte[] stripped = RespectWatermark.strip(plain);
        String expectedHash = mod.get("hash").getAsString();
        String actualHash = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(CryptoUtil.sha256(stripped));
        if (!expectedHash.equals(actualHash)) {
            throw new SecurityException("hash mismatch for module " + id);
        }
        if (blob.has("hash") && !blob.get("hash").getAsString()
                .equals(Base64.getUrlEncoder().withoutPadding()
                        .encodeToString(CryptoUtil.sha256(plain)))) {
            throw new SecurityException("transport hash mismatch for module " + id);
        }
        return plain;
    }

    private void defineJar(byte[] jar) throws Exception {
        java.util.Map<String, byte[]> pending = new java.util.LinkedHashMap<>();
        try {
            try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(jar))) {
                ZipEntry entry;
                byte[] buf = new byte[8192];
                while ((entry = zis.getNextEntry()) != null) {
                    if (entry.isDirectory() || !entry.getName().endsWith(".class")) continue;
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    int n;
                    while ((n = zis.read(buf)) != -1) out.write(buf, 0, n);
                    String className = entry.getName().replace('/', '.').substring(0, entry.getName().length() - 6);
                    pending.put(className, out.toByteArray());
                }
            }

            // Multi-pass resolution to define all classes without retaining bytecode
            int remaining = pending.size();
            for (int pass = 0; pass < 5 && !pending.isEmpty(); pass++) {
                var it = pending.entrySet().iterator();
                while (it.hasNext()) {
                    var e = it.next();
                    try {
                        loader.defineClassDirect(e.getKey(), e.getValue());
                        java.util.Arrays.fill(e.getValue(), (byte) 0);
                        it.remove();
                    } catch (NoClassDefFoundError ignored) {
                        // Will be resolved in subsequent pass
                    }
                }
                if (pending.size() == remaining && pass > 0) {
                    // Try forcing remaining
                    for (var e : pending.entrySet()) {
                        try {
                            loader.defineClassDirect(e.getKey(), e.getValue());
                        } catch (Throwable ignored) {}
                        java.util.Arrays.fill(e.getValue(), (byte) 0);
                    }
                    pending.clear();
                    break;
                }
                remaining = pending.size();
            }
        } finally {
            for (byte[] b : pending.values()) {
                if (b != null) java.util.Arrays.fill(b, (byte) 0);
            }
            pending.clear();
            if (jar != null) java.util.Arrays.fill(jar, (byte) 0);
        }
    }

    private void verifyManifestSignature(JsonObject manifest) throws Exception {
        String pinned = AuthConfig.getServerPubkeyB64();
        if (pinned == null || pinned.isBlank()) return;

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

    private static final String BUNDLED_PATH = "assets/respect/modules/";

    public void loadBundled() throws Exception {
        ClassLoader cl = RemoteModuleManager.class.getClassLoader();
        try (InputStream in = cl.getResourceAsStream(BUNDLED_PATH + "manifest.json")) {
            if (in == null) {
                throw new IllegalStateException("bundled modules missing — build with -PrespectSelfContained=true");
            }
            JsonArray modules = JsonParser.parseString(
                    new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonArray();

            loader = new ModuleClassLoader(cl);
            for (JsonElement el : modules) {
                JsonObject mod = el.getAsJsonObject();
                try (InputStream jarIn = cl.getResourceAsStream(BUNDLED_PATH + mod.get("jar").getAsString())) {
                    if (jarIn == null) {
                        throw new IllegalStateException("bundled module jar missing: " + mod.get("jar"));
                    }
                    byte[] jarBytes = jarIn.readAllBytes();
                    defineJar(jarBytes);
                    kat.respect.b2.auth.DrmProtection.wipe(jarBytes);
                }
            }
            for (JsonElement el : modules) {
                instantiate(el.getAsJsonObject());
            }
        }
    }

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
            try (InputStream in = Files.newInputStream(jar)) {
                defineJar(in.readAllBytes());
            }
        }
        for (JsonElement el : modules) {
            JsonObject mod = el.getAsJsonObject();
            instantiate(mod);
        }
    }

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

    public void lockAll() {
        for (Module mod : loaded) {
            if (mod.isEnabled()) mod.setEnabled(false);
        }
    }

    public void reset() {
        ModuleManager.INSTANCE.clear();
        loaded.clear();
        loader = null;
    }
}
